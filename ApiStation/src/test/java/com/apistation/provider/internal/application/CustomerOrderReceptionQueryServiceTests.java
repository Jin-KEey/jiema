package com.apistation.provider.internal.application;

import com.apistation.message.api.CustomerSmsMessagePage;
import com.apistation.message.api.CustomerSmsMessageReader;
import com.apistation.message.api.CustomerSmsMessageView;
import com.apistation.provider.api.CustomerSmsNumberReader;
import com.apistation.provider.api.CustomerSmsNumberView;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CustomerOrderReceptionQueryServiceTests {

    @Mock private CustomerSmsNumberReader numberReader;
    @Mock private CustomerSmsMessageReader messageReader;

    private CustomerOrderReceptionQueryService service;

    @BeforeEach
    void setUp() {
        service = new CustomerOrderReceptionQueryService(
                numberReader,
                messageReader,
                Clock.fixed(Instant.parse("2026-08-01T10:20:00Z"), ZoneOffset.UTC));
    }

    @Test
    void absentOrExpiredNumberHidesMessagesWithoutReadingThem() {
        LocalDateTime cutoff = LocalDateTime.of(2026, 8, 1, 10, 0);
        LocalDateTime now = LocalDateTime.of(2026, 8, 1, 10, 20);
        when(numberReader.getOwned(7L, "SO-ONE", cutoff, now))
                .thenReturn(Optional.empty());

        var result = service.getMine(7L, "so-one", 0, 20);

        assertNull(result.phoneNumber());
        assertEquals(0, result.messages().totalElements());
        verify(messageReader, never()).getOwned(any());
    }

    @Test
    void visibleNumberAllowsMessageDelivery() {
        LocalDateTime cutoff = LocalDateTime.of(2026, 8, 1, 10, 0);
        LocalDateTime now = LocalDateTime.of(2026, 8, 1, 10, 20);
        when(numberReader.getOwned(7L, "SO-ONE", cutoff, now))
                .thenReturn(Optional.of(new CustomerSmsNumberView(
                        "+8613800000000",
                        "+86138****0000",
                        "ACTIVE",
                        LocalDateTime.of(2026, 8, 1, 10, 10),
                        LocalDateTime.of(2026, 8, 1, 10, 30))));
        when(messageReader.getOwned(any())).thenReturn(new CustomerSmsMessagePage(
                List.of(new CustomerSmsMessageView(
                        "code 123456",
                        "123456",
                        LocalDateTime.of(2026, 8, 1, 10, 15))),
                0,
                20,
                1,
                1));

        var result = service.getMine(7L, "SO-ONE", 0, 20);

        assertEquals("+8613800000000", result.phoneNumber());
        assertEquals(1, result.messages().totalElements());
        assertEquals("123456", result.messages().items().getFirst().verificationCode());
    }
}
