package com.lamprino.marketdata.application.ingestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;
import org.springframework.web.client.ResourceAccessException;

class ProviderCallsTest {
    @Test
    void spacesAttemptsPerProviderAndBacksOffUntilExhaustion() {
        var time = new AtomicLong();
        var attempts = new ArrayList<Long>();
        var limits = new ProviderCalls.Limits(Duration.ofMillis(15), 3, Duration.ofMillis(10));
        var calls = new ProviderCalls(Map.of("fixture", limits), time::get, time::addAndGet);

        assertThatThrownBy(() -> calls.request("fixture", () -> {
            attempts.add(time.get());
            throw new ResourceAccessException("timeout");
        })).hasMessage("timeout");
        assertThat(attempts).containsExactly(0L, 15_000_000L, 35_000_000L);
        assertThat(calls.request("other", time::get)).isEqualTo(35_000_000L);
        assertThat(calls.request("fixture", time::get)).isEqualTo(50_000_000L);
    }
}
