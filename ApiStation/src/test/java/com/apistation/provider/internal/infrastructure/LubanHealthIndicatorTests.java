package com.apistation.provider.internal.infrastructure;

import com.apistation.common.api.observability.OperationalMetrics;
import com.apistation.provider.api.SmsProviderException;
import com.apistation.provider.api.SmsProviderFailureType;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.boot.health.contributor.Status;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LubanHealthIndicatorTests {

    private static final Instant NOW = Instant.parse("2026-08-04T12:00:00Z");
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void validatesBalanceWithoutExposingItAndCachesSuccessfulProbe() throws Exception {
        LubanApiClient client = mock(LubanApiClient.class);
        OperationalMetrics metrics = mock(OperationalMetrics.class);
        MutableClock clock = new MutableClock(NOW);
        when(client.getBalance()).thenReturn(objectMapper.readTree(
                "{\"code\":0,\"msg\":\"\",\"balance\":\"96.72\"}"));
        LubanHealthIndicator indicator = new LubanHealthIndicator(client, metrics, clock);

        var first = indicator.health();
        clock.set(NOW.plusSeconds(29));
        var cached = indicator.health();

        assertEquals(Status.UP, first.getStatus());
        assertEquals(Status.UP, cached.getStatus());
        assertEquals("LUBAN", first.getDetails().get("provider"));
        assertEquals(1, first.getDetails().size());
        verify(client, times(1)).getBalance();
        verify(metrics).recordProviderCall(
                eq("LUBAN"), eq("GET_BALANCE"), eq("SUCCESS"), any(Duration.class));
    }

    @Test
    void invalidOrFailedProbeIsDownWithoutExceptionOrUpstreamBodyDetails() throws Exception {
        LubanApiClient client = mock(LubanApiClient.class);
        OperationalMetrics metrics = mock(OperationalMetrics.class);
        MutableClock clock = new MutableClock(NOW);
        when(client.getBalance()).thenReturn(objectMapper.readTree(
                "{\"code\":0,\"balance\":96.72}"));
        LubanHealthIndicator indicator = new LubanHealthIndicator(client, metrics, clock);

        var invalid = indicator.health();

        assertEquals(Status.DOWN, invalid.getStatus());
        assertEquals(1, invalid.getDetails().size());
        verify(metrics).recordProviderCall(
                eq("LUBAN"), eq("GET_BALANCE"), eq("FAILED"), any(Duration.class));

        clock.set(NOW.plusSeconds(31));
        when(client.getBalance()).thenReturn(objectMapper.readTree(
                "{\"code\":4294967296,\"balance\":\"96.72\"}"));
        assertEquals(Status.DOWN, indicator.health().getStatus());

        clock.set(NOW.plusSeconds(62));
        when(client.getBalance()).thenThrow(new SmsProviderException(
                "LUBAN", SmsProviderFailureType.AUTHENTICATION_FAILED, null));
        assertEquals(Status.DOWN, indicator.health().getStatus());
    }

    private static final class MutableClock extends Clock {
        private final AtomicReference<Instant> current;

        private MutableClock(Instant initial) {
            current = new AtomicReference<>(initial);
        }

        void set(Instant value) {
            current.set(value);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current.get();
        }
    }
}
