package com.apistation.provider.internal.infrastructure;

import com.apistation.provider.api.SmsAllocationQuery;
import com.apistation.provider.api.SmsAllocationSnapshot;
import com.apistation.provider.api.SmsCancellationRequest;
import com.apistation.provider.api.SmsCancellationResult;
import com.apistation.provider.api.SmsCancellationStatus;
import com.apistation.provider.api.SmsMessageBatch;
import com.apistation.provider.api.SmsMessageQuery;
import com.apistation.provider.api.SmsNumberAcquisitionRequest;
import com.apistation.provider.api.SmsNumberAllocation;
import com.apistation.provider.api.SmsProvider;
import com.apistation.provider.api.SmsProviderCapabilities;
import com.apistation.provider.api.SmsProviderException;
import com.apistation.provider.api.SmsProviderFailureType;
import com.apistation.provider.api.SmsProviderMessage;
import com.fasterxml.jackson.databind.JsonNode;
import com.apistation.provider.api.SmsProductMode;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Objects;

final class LubanSmsProvider implements SmsProvider {

    private static final SmsProviderCapabilities CAPABILITIES =
            new SmsProviderCapabilities(true, false, true);
    private static final int MAX_OBSERVED_MESSAGES = 10_000;
    private static final String KEYWORD_ALLOCATION_PREFIX = "KEYWORD:";

    private final LubanApiClient client;
    private final LubanProviderProperties properties;
    private final Clock clock;
    private final Map<String, Instant> firstMessageObservedAt = java.util.Collections.synchronizedMap(
            new LinkedHashMap<>(128, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Instant> eldest) {
                    return size() > MAX_OBSERVED_MESSAGES;
                }
            });

    LubanSmsProvider(
            LubanApiClient client,
            LubanProviderProperties properties,
            Clock clock) {
        this.client = Objects.requireNonNull(client, "client must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Override
    public String providerCode() {
        return LubanApiClient.PROVIDER_CODE;
    }

    @Override
    public SmsProviderCapabilities capabilities() {
        return CAPABILITIES;
    }

    @Override
    public SmsNumberAllocation acquireNumber(SmsNumberAcquisitionRequest request)
            throws SmsProviderException {
        Objects.requireNonNull(request, "request must not be null");
        if (!properties.currency().equals(request.currency())) {
            throw failure(SmsProviderFailureType.INVALID_REQUEST);
        }
        if (request.productType() == SmsProductMode.GENERAL_SMS) {
            return acquireKeywordNumber(request);
        }
        JsonNode root = client.getNumber(request.externalProductCode());
        requireSuccess(root, true);
        Instant allocatedAt = clock.instant();
        try {
            return new SmsNumberAllocation(
                    providerCode(),
                    flexibleIdentifier(root.get("request_id"), 128),
                    textual(root.get("number"), 21),
                    request.countryCode(),
                    request.quotedCost(),
                    properties.currency(),
                    allocatedAt,
                    allocatedAt.plus(properties.allocationTtl()));
        } catch (IllegalArgumentException exception) {
            throw failure(SmsProviderFailureType.OUTCOME_UNKNOWN);
        }
    }

    @Override
    public SmsAllocationSnapshot queryAllocation(SmsAllocationQuery query)
            throws SmsProviderException {
        Objects.requireNonNull(query, "query must not be null");
        throw failure(SmsProviderFailureType.UNSUPPORTED_OPERATION);
    }

    @Override
    public SmsCancellationResult cancelAllocation(SmsCancellationRequest request)
            throws SmsProviderException {
        Objects.requireNonNull(request, "request must not be null");
        if (request.productType() == SmsProductMode.GENERAL_SMS) {
            JsonNode root = client.delKeywordNumber(keywordPhone(request.externalAllocationId()));
            requireSuccess(root, true);
            return new SmsCancellationResult(
                    providerCode(), request.externalAllocationId(),
                    SmsCancellationStatus.CANCELLED, clock.instant());
        }
        JsonNode root = client.setStatusRejected(request.externalAllocationId());
        requireSuccess(root, true);
        String message = textual(root.get("msg"), 64);
        if (!"success".equalsIgnoreCase(message)) {
            throw failure(SmsProviderFailureType.OUTCOME_UNKNOWN);
        }
        return new SmsCancellationResult(
                providerCode(),
                request.externalAllocationId(),
                SmsCancellationStatus.CANCELLED,
                clock.instant());
    }

    @Override
    public SmsMessageBatch pullMessages(SmsMessageQuery query) throws SmsProviderException {
        Objects.requireNonNull(query, "query must not be null");
        if (query.productType() == SmsProductMode.GENERAL_SMS) {
            return pullKeywordMessages(query);
        }
        Instant pulledAt = clock.instant();
        JsonNode root = client.getSms(query.externalAllocationId());
        int code = responseCode(root);
        String message = textual(root.get("msg"), 64);
        if (code == 0 && "wait".equalsIgnoreCase(message)) {
            return batch(query.externalAllocationId(), List.of(), pulledAt);
        }
        if (code == 400 && "wrong_status".equalsIgnoreCase(message)) {
            throw failure(SmsProviderFailureType.ALLOCATION_NOT_FOUND);
        }
        if (code != 0) {
            if (isAuthenticationFailure(root)) {
                throw failure(SmsProviderFailureType.AUTHENTICATION_FAILED);
            }
            throw failure(SmsProviderFailureType.INVALID_RESPONSE);
        }
        if (!"success".equalsIgnoreCase(message)) {
            throw failure(SmsProviderFailureType.INVALID_RESPONSE);
        }

        String codeValue = textual(root.get("sms_code"), 4096);
        Instant receivedAt = firstMessageObservedAt.computeIfAbsent(
                query.externalAllocationId(), ignored -> pulledAt);
        if (query.receivedAfter() != null && !receivedAt.isAfter(query.receivedAfter())) {
            return batch(query.externalAllocationId(), List.of(), pulledAt);
        }
        SmsProviderMessage providerMessage;
        try {
            providerMessage = new SmsProviderMessage(
                    providerCode(),
                    query.externalAllocationId(),
                    stableMessageId(query.externalAllocationId(), codeValue),
                    codeValue,
                    receivedAt);
        } catch (IllegalArgumentException exception) {
            throw failure(SmsProviderFailureType.INVALID_RESPONSE);
        }
        return batch(query.externalAllocationId(), List.of(providerMessage), pulledAt);
    }

    private SmsNumberAllocation acquireKeywordNumber(SmsNumberAcquisitionRequest request)
            throws SmsProviderException {
        JsonNode root = client.getKeywordNumber(null);
        requireSuccess(root, true);
        String phone = textual(root.get("phone"), 21);
        Instant allocatedAt = clock.instant();
        try {
            return new SmsNumberAllocation(
                    providerCode(), KEYWORD_ALLOCATION_PREFIX + phone, phone,
                    request.countryCode(), request.quotedCost(), properties.currency(),
                    allocatedAt, allocatedAt.plus(properties.allocationTtl()));
        } catch (IllegalArgumentException exception) {
            throw failure(SmsProviderFailureType.OUTCOME_UNKNOWN);
        }
    }

    private SmsMessageBatch pullKeywordMessages(SmsMessageQuery query)
            throws SmsProviderException {
        Instant pulledAt = clock.instant();
        JsonNode root = client.getKeywordSms(
                keywordPhone(query.externalAllocationId()), query.receptionKeyword());
        int code = responseCode(root);
        String message = optionalText(root == null ? null : root.get("msg"), 4096);
        if (code == 400 && message != null && message.contains("尚未收到短信")) {
            return batch(query.externalAllocationId(), List.of(), pulledAt);
        }
        if (code != 0) {
            if (isAuthenticationFailure(root)) {
                throw failure(SmsProviderFailureType.AUTHENTICATION_FAILED);
            }
            throw failure(SmsProviderFailureType.INVALID_RESPONSE);
        }
        if (message == null) {
            throw failure(SmsProviderFailureType.INVALID_RESPONSE);
        }
        Instant receivedAt = firstMessageObservedAt.computeIfAbsent(
                query.externalAllocationId(), ignored -> pulledAt);
        if (query.receivedAfter() != null && !receivedAt.isAfter(query.receivedAfter())) {
            return batch(query.externalAllocationId(), List.of(), pulledAt);
        }
        try {
            SmsProviderMessage providerMessage = new SmsProviderMessage(
                    providerCode(), query.externalAllocationId(),
                    stableMessageId(query.externalAllocationId(), message), message, receivedAt);
            return batch(query.externalAllocationId(), List.of(providerMessage), pulledAt);
        } catch (IllegalArgumentException exception) {
            throw failure(SmsProviderFailureType.INVALID_RESPONSE);
        }
    }

    private static String keywordPhone(String externalAllocationId)
            throws SmsProviderException {
        if (externalAllocationId == null
                || !externalAllocationId.startsWith(KEYWORD_ALLOCATION_PREFIX)) {
            throw invalidResponse();
        }
        String phone = externalAllocationId.substring(KEYWORD_ALLOCATION_PREFIX.length());
        if (!phone.matches("\\+?[0-9]{4,20}")) {
            throw invalidResponse();
        }
        return phone;
    }

    private SmsMessageBatch batch(
            String externalAllocationId,
            List<SmsProviderMessage> messages,
            Instant pulledAt) {
        return new SmsMessageBatch(
                providerCode(), externalAllocationId, messages, pulledAt, false);
    }

    private void requireSuccess(JsonNode root, boolean sideEffect) throws SmsProviderException {
        int code = responseCode(root);
        if (code == 0) {
            return;
        }
        if (isAuthenticationFailure(root)) {
            throw failure(SmsProviderFailureType.AUTHENTICATION_FAILED);
        }
        throw failure(sideEffect
                ? SmsProviderFailureType.OUTCOME_UNKNOWN
                : SmsProviderFailureType.INVALID_RESPONSE);
    }

    private static int responseCode(JsonNode root) throws SmsProviderException {
        JsonNode code = root == null ? null : root.get("code");
        if (code == null || !code.isIntegralNumber() || !code.canConvertToInt()) {
            throw invalidResponse();
        }
        return code.intValue();
    }

    private static boolean isAuthenticationFailure(JsonNode root) {
        JsonNode message = root == null ? null : root.get("msg");
        return message != null && message.isTextual()
                && message.textValue().toLowerCase(Locale.ROOT).contains("apikey");
    }

    private static String flexibleIdentifier(JsonNode node, int maxLength)
            throws SmsProviderException {
        if (node != null && node.isIntegralNumber() && node.canConvertToLong()
                && node.longValue() >= 0) {
            return Long.toString(node.longValue());
        }
        return textual(node, maxLength);
    }

    private static String textual(JsonNode node, int maxLength) throws SmsProviderException {
        if (node == null || !node.isTextual()) {
            throw invalidResponse();
        }
        String value = node.textValue().strip();
        if (value.isEmpty() || value.length() > maxLength
                || value.codePoints().anyMatch(LubanSmsProvider::unsafeCharacter)) {
            throw invalidResponse();
        }
        return value;
    }

    private static String optionalText(JsonNode node, int maxLength)
            throws SmsProviderException {
        if (node == null || node.isNull()) {
            return null;
        }
        if (!node.isTextual()) {
            throw invalidResponse();
        }
        String value = node.textValue();
        if (value.isBlank() || value.length() > maxLength
                || value.codePoints().anyMatch(codePoint ->
                Character.getType(codePoint) == Character.FORMAT)) {
            throw invalidResponse();
        }
        return value;
    }

    private static boolean unsafeCharacter(int codePoint) {
        int type = Character.getType(codePoint);
        return Character.isISOControl(codePoint) || type == Character.FORMAT;
    }

    private String stableMessageId(String requestId, String verificationCode) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] codeDigest = digest.digest(verificationCode.getBytes(StandardCharsets.UTF_8));
            digest.reset();
            digest.update(providerCode().getBytes(StandardCharsets.UTF_8));
            digest.update((byte) 0);
            digest.update(requestId.getBytes(StandardCharsets.UTF_8));
            digest.update((byte) 0);
            digest.update(codeDigest);
            return "LUBAN-MSG-" + HexFormat.of().formatHex(digest.digest()).substring(0, 48);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable");
        }
    }

    private SmsProviderException failure(SmsProviderFailureType type) {
        return new SmsProviderException(providerCode(), type, null);
    }

    private static SmsProviderException invalidResponse() {
        return new SmsProviderException(
                LubanApiClient.PROVIDER_CODE,
                SmsProviderFailureType.INVALID_RESPONSE,
                null);
    }
}
