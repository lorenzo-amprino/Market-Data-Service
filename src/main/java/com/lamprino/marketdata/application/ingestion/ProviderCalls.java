package com.lamprino.marketdata.application.ingestion;

import java.time.Duration;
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
                         @DefaultValue("1s") Duration backoff) {
        public Limits {
            if (!spacing.isPositive() || attempts < 1 || !backoff.isPositive()) {
                throw new IllegalArgumentException("Provider spacing, attempts and backoff must be positive");
            }
        }
    }

    private static final Limits DEFAULT = new Limits(Duration.ofSeconds(1), 3, Duration.ofSeconds(1));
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
        gates.computeIfAbsent(provider, ignored -> new Gate()).acquire(limits.getOrDefault(provider, DEFAULT));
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
        private Long last;

        synchronized void acquire(Limits policy) {
            if (last != null) {
                long remaining = policy.spacing().toNanos() - (nanos.getAsLong() - last);
                if (remaining > 0) {
                    pause.accept(remaining);
                }
            }
            last = nanos.getAsLong();
        }
    }
}
