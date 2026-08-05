package com.apistation.message;

import com.apistation.message.api.ReceiveSmsCommand;
import com.apistation.message.api.ReceiveSmsResult;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class MessageApiContractTests {

    @Test
    void commandNormalizesIdentifiersAndRedactsSensitiveContent() {
        ReceiveSmsCommand command = new ReceiveSmsCommand(
                " mock ", " allocation-1 ", " message-1 ", "验证码 654321", Instant.EPOCH);

        assertEquals("MOCK", command.providerCode());
        assertEquals("allocation-1", command.externalAllocationId());
        assertEquals("message-1", command.externalMessageId());
        assertFalse(command.toString().contains("654321"));
        assertFalse(command.toString().contains("验证码"));
    }

    @Test
    void commandRejectsUnsafeOrUnboundedInput() {
        assertThrows(IllegalArgumentException.class, () -> new ReceiveSmsCommand(
                "bad code", "allocation", "message", "content", Instant.EPOCH));
        assertThrows(IllegalArgumentException.class, () -> new ReceiveSmsCommand(
                "MOCK", "allo\ncation", "message", "content", Instant.EPOCH));
        assertThrows(IllegalArgumentException.class, () -> new ReceiveSmsCommand(
                "MOCK", "allocation", "message", " ", Instant.EPOCH));
        assertThrows(IllegalArgumentException.class, () -> new ReceiveSmsCommand(
                "MOCK", "allocation", "message", "x".repeat(4097), Instant.EPOCH));
    }

    @Test
    void resultContainsOnlyControlledReceiptMetadata() {
        ReceiveSmsResult result = new ReceiveSmsResult("SO-1", "MSG-1", true, false, true);

        assertEquals("SO-1", result.orderNo());
        assertEquals("MSG-1", result.externalMessageId());
        assertFalse(result.toString().contains("content"));
    }
}
