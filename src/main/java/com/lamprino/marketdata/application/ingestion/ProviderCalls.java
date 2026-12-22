package com.lamprino.marketdata.application.ingestion;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongConsumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;

@Component
@EnableConfigurationProperties(ProviderCalls.Settings.class)
public class ProviderCalls {
    @ConfigurationProperties("market-data.ingestion")
    public record Settings(Map<String, Limits> providers) {}

    public record Limits(@DefaultValue("1s") Duration spacing, @DefaultValue("3") int attempts,
                         @DefaultValue("1s") Duration backoff, List<Quota> quotas) {
        public Limits {
            quotas = quotas == null ? List.of() : List.copyOf(quotas);
            if (!spacing.isPositive() || attempts < 1 || !backoff.isPositive()) {
                throw new IllegalArgumentException("Provider spacing, attempts and backoff must be positive");
            }
        }
    }

    public record Quota(int requests, Duration window) {
        public Quota {
            if (requests < 1 || window == null || !window.isPositive()) {
                throw new IllegalArgumentException("Provider quota requests and window must be positive");
            }
        }
    }

    private static final Limits DEFAULT = new Limits(Duration.ofSeconds(1), 3, Duration.ofSeconds(1), List.of());
    private final Map<String, Limits> limits;
    private final Map<String, Gate> gates = new ConcurrentHashMap<>();
    private final LongSupplier nanos;
    private final LongConsumer pause;

    @Autowired
    public ProviderCalls(Settings settings) {
        this(settings.providers() == null ? Map.of() : settings.providers(), System::nanoTime, delay -> {
            try {
                Thread.sleep(Duration.ofNanos(delay));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Provider request interrupted", interrupted);
            }
        });
    }

    ProviderCalls(Map<String, Limits> limits, LongSupplier nanos, LongConsumer pause) {
        this.limits = limits;
        this.nanos = nanos;
        this.pause = pause;
    }

    public <T> T request(String provider, Supplier<T> request) {
        return retry(provider, () -> {
            acquire(provider);
            return request.get();
        });
    }

    public void acquire(String provider) {
        gates.computeIfAbsent(provider, key -> new Gate(limits.getOrDefault(key, DEFAULT))).acquire();
    }

    <T> T retry(String provider, Supplier<T> operation) {
        var policy = limits.getOrDefault(provider, DEFAULT);
        var delay = policy.backoff();
        for (int attempt = 1; ; attempt++) {
            try {
                return operation.get();
            } catch (ResourceAccessException | RestClientResponseException failure) {
                if (attempt >= policy.attempts() || failure instanceof RestClientResponseException response
                        && !response.getStatusCode().is5xxServerError() && response.getStatusCode().value() != 429) {
                    throw failure;
                }
                LoggerFactory.getLogger(ProviderCalls.class).warn("provider={} attempt={} retryAfter={}",
                        provider, attempt, delay);
                pause.accept(delay.toNanos());
                delay = delay.multipliedBy(2);
            }
        }
    }

    private class Gate {
        private final Limits policy;
        private final List<QuotaWindow> windows;
        private Long last;

        Gate(Limits policy) {
            this.policy = policy;
            windows = policy.quotas().stream().map(QuotaWindow::new).toList();
        }

        synchronized void acquire() {
            while (true) {
                long now = nanos.getAsLong();
                long remaining = last == null ? 0 : policy.spacing().toNanos() - (now - last);
                for (var window : windows) {
                    remaining = Math.max(remaining, window.delay(now));
                }
                if (remaining <= 0) {
                    windows.forEach(window -> window.attempts.addLast(now));
                    last = now;
                    return;
                }
                pause.accept(remaining);
            }
        }
    }

    private static class QuotaWindow {
        private final Quota quota;
        private final ArrayDeque<Long> attempts = new ArrayDeque<>();

        QuotaWindow(Quota quota) {
            this.quota = quota;
        }

        long delay(long now) {
            long window = quota.window().toNanos();
            while (!attempts.isEmpty() && now - attempts.getFirst() >= window) {
                attempts.removeFirst();
            }
            return attempts.size() < quota.requests() ? 0 : window - (now - attempts.getFirst());
        }
    }
}
