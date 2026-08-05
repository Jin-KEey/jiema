package com.apistation.provider.internal.infrastructure;

import com.apistation.provider.api.SmsProviderException;
import com.apistation.provider.api.SmsProviderFailureType;
import com.apistation.provider.internal.domain.ProviderHistoryReader;
import com.apistation.provider.internal.domain.ProviderReconciliationSource;
import com.fasterxml.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

final class LubanProviderHistoryReader implements ProviderHistoryReader {

    private final LubanApiClient client;
    private final String currency;

    LubanProviderHistoryReader(LubanApiClient client, LubanProviderProperties properties) {
        this.client = client;
        this.currency = properties.currency();
    }

    @Override
    public List<ProviderReconciliationSource> readPage(String language, int page)
            throws SmsProviderException {
        JsonNode root = client.smsHistory(language, page);
        JsonNode code = root.get("code");
        JsonNode items = root.get("msg");
        if (code == null || !code.isIntegralNumber() || !code.canConvertToInt()
                || code.intValue() != 0
                || items == null || !items.isArray()) {
            throw invalidResponse();
        }
        List<ProviderReconciliationSource> result = new ArrayList<>();
        for (JsonNode item : items) {
            result.add(new ProviderReconciliationSource(
                    LubanApiClient.PROVIDER_CODE,
                    identifier(item.get("request_id")),
                    text(item.get("status"), 32),
                    money(item.get("cost")),
                    currency,
                    hasSmsCode(item.get("sms_code")),
                    null));
        }
        return List.copyOf(result);
    }

    private static String identifier(JsonNode node) throws SmsProviderException {
        if (node != null && node.isIntegralNumber() && node.canConvertToLong()
                && node.longValue() >= 0) {
            return Long.toString(node.longValue());
        }
        return text(node, 128);
    }

    private static String text(JsonNode node, int maxLength) throws SmsProviderException {
        if (node == null || !node.isTextual()) {
            throw invalidResponse();
        }
        String value = node.textValue().strip();
        if (value.isEmpty() || value.length() > maxLength
                || value.codePoints().anyMatch(Character::isISOControl)) {
            throw invalidResponse();
        }
        return value;
    }

    private static BigDecimal money(JsonNode node) throws SmsProviderException {
        try {
            BigDecimal value = node != null && node.isNumber()
                    ? node.decimalValue()
                    : new BigDecimal(text(node, 64));
            BigDecimal normalized = value.setScale(4, RoundingMode.UNNECESSARY);
            if (normalized.signum() < 0 || normalized.precision() - normalized.scale() > 15) {
                throw invalidResponse();
            }
            return normalized;
        } catch (ArithmeticException | NumberFormatException exception) {
            throw invalidResponse();
        }
    }

    private static boolean hasSmsCode(JsonNode node) throws SmsProviderException {
        if (node == null || node.isNull()) {
            return false;
        }
        if (!node.isTextual()) {
            throw invalidResponse();
        }
        return !node.textValue().isBlank();
    }

    private static SmsProviderException invalidResponse() {
        return new SmsProviderException(
                LubanApiClient.PROVIDER_CODE,
                SmsProviderFailureType.INVALID_RESPONSE,
                null);
    }
}
