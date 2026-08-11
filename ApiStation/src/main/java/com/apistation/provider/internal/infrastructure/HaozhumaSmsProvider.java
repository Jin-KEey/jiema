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
import com.apistation.provider.api.SmsProductMode;
import com.apistation.provider.api.SmsProvider;
import com.apistation.provider.api.SmsProviderCapabilities;
import com.apistation.provider.api.SmsProviderException;
import com.apistation.provider.api.SmsProviderFailureType;
import com.apistation.provider.api.SmsProviderMessage;
import com.fasterxml.jackson.databind.JsonNode;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Haozhuma adapter limited to number allocation, SMS polling and release. */
final class HaozhumaSmsProvider implements SmsProvider {

    private static final SmsProviderCapabilities CAPABILITIES =
            new SmsProviderCapabilities(true, false, true);
    private static final int MAX_OBSERVED_MESSAGES = 10_000;
    private static final String ALLOCATION_PREFIX = "HZ:";

    private final HaozhumaApiClient client;
    private final HaozhumaProviderProperties properties;
    private final Clock clock;
    private final Map<String, Instant> firstMessageObservedAt = java.util.Collections.synchronizedMap(
            new LinkedHashMap<>(128, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Instant> eldest) {
                    return size() > MAX_OBSERVED_MESSAGES;
                }
            });

    HaozhumaSmsProvider(HaozhumaApiClient client, HaozhumaProviderProperties properties, Clock clock) {
        this.client = Objects.requireNonNull(client, "client must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Override
    public String providerCode() { return HaozhumaApiClient.PROVIDER_CODE; }

    @Override
    public SmsProviderCapabilities capabilities() { return CAPABILITIES; }

    @Override
    public SmsNumberAllocation acquireNumber(SmsNumberAcquisitionRequest request)
            throws SmsProviderException {
        Objects.requireNonNull(request, "request must not be null");
        if (request.productType() != SmsProductMode.VERIFICATION_CODE) {
            throw failure(SmsProviderFailureType.PRODUCT_UNSUPPORTED);
        }
        if (!properties.currency().equals(request.currency())) {
            throw failure(SmsProviderFailureType.INVALID_REQUEST);
        }
        String sid = request.externalProductCode().strip();
        try {
            String uid = request.externalProductUid();
            JsonNode root = uid == null ? client.getNumber(sid) : client.getNumber(sid, uid);
            if (!success(root)) {
                throw classify(root, true);
            }
            String phone = HaozhumaApiClient.text(root.get("phone"), 21);
            if (phone == null || !phone.matches("\\+?[0-9]{4,20}")) {
                throw failure(SmsProviderFailureType.OUTCOME_UNKNOWN);
            }
            Instant allocatedAt = clock.instant();
            return new SmsNumberAllocation(providerCode(), allocationId(sid, phone), phone,
                    request.countryCode(), request.quotedCost(), properties.currency(),
                    allocatedAt, allocatedAt.plus(properties.allocationTtl()));
        } catch (IllegalArgumentException exception) {
            throw failure(SmsProviderFailureType.INVALID_REQUEST);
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
        if (request.productType() != SmsProductMode.VERIFICATION_CODE) {
            throw failure(SmsProviderFailureType.PRODUCT_UNSUPPORTED);
        }
        Allocation allocation;
        try {
            allocation = parseAllocationId(request.externalAllocationId());
            JsonNode root = client.cancelRecv(allocation.sid(), allocation.phone());
            if (!success(root)) {
                throw classify(root, true);
            }
            return new SmsCancellationResult(providerCode(), request.externalAllocationId(),
                    SmsCancellationStatus.CANCELLED, clock.instant());
        } catch (IllegalArgumentException exception) {
            throw failure(SmsProviderFailureType.INVALID_REQUEST);
        }
    }

    @Override
    public SmsMessageBatch pullMessages(SmsMessageQuery query) throws SmsProviderException {
        Objects.requireNonNull(query, "query must not be null");
        if (query.productType() != SmsProductMode.VERIFICATION_CODE) {
            throw failure(SmsProviderFailureType.PRODUCT_UNSUPPORTED);
        }
        Allocation allocation;
        try {
            allocation = parseAllocationId(query.externalAllocationId());
            Instant pulledAt = clock.instant();
            JsonNode root = client.getMessage(allocation.sid(), allocation.phone());
            int code = HaozhumaApiClient.responseCode(root);
            if (success(root)) {
                String sms = HaozhumaApiClient.text(root.get("sms"), 4096);
                if (sms == null) {
                    throw failure(SmsProviderFailureType.INVALID_RESPONSE);
                }
                Instant receivedAt = firstMessageObservedAt.computeIfAbsent(
                        query.externalAllocationId(), ignored -> pulledAt);
                if (query.receivedAfter() != null && !receivedAt.isAfter(query.receivedAfter())) {
                    return batch(query.externalAllocationId(), List.of(), pulledAt);
                }
                SmsProviderMessage message = new SmsProviderMessage(
                        providerCode(), query.externalAllocationId(),
                        stableMessageId(query.externalAllocationId(), sms), sms, receivedAt);
                return batch(query.externalAllocationId(), List.of(message), pulledAt);
            }
            if (HaozhumaApiClient.isAuthenticationFailure(root)) {
                throw failure(SmsProviderFailureType.AUTHENTICATION_FAILED);
            }
            String msg = HaozhumaApiClient.text(root == null ? null : root.get("msg"), 256);
            if (isWaitingMessage(msg)) {
                return batch(query.externalAllocationId(), List.of(), pulledAt);
            }
            if (isAllocationMissing(msg, code)) {
                throw failure(SmsProviderFailureType.ALLOCATION_NOT_FOUND);
            }
            throw failure(SmsProviderFailureType.INVALID_RESPONSE);
        } catch (IllegalArgumentException exception) {
            throw failure(SmsProviderFailureType.INVALID_REQUEST);
        }
    }

    private static SmsMessageBatch batch(String allocationId, List<SmsProviderMessage> messages, Instant pulledAt) {
        return new SmsMessageBatch(HaozhumaApiClient.PROVIDER_CODE, allocationId, messages, pulledAt, false);
    }

    private static String allocationId(String sid, String phone) {
        return ALLOCATION_PREFIX + sid + ":" + phone;
    }

    private static Allocation parseAllocationId(String value) {
        if (value == null || !value.startsWith(ALLOCATION_PREFIX)) {
            throw new IllegalArgumentException("Haozhuma allocation id is invalid");
        }
        String raw = value.substring(ALLOCATION_PREFIX.length());
        int separator = raw.indexOf(':');
        if (separator <= 0 || separator == raw.length() - 1) {
            throw new IllegalArgumentException("Haozhuma allocation id is invalid");
        }
        String sid = raw.substring(0, separator);
        String phone = raw.substring(separator + 1);
        if (!sid.matches("[1-9][0-9]{0,9}") || !phone.matches("\\+?[0-9]{4,20}")) {
            throw new IllegalArgumentException("Haozhuma allocation id is invalid");
        }
        return new Allocation(sid, phone);
    }

    private static boolean success(JsonNode root) {
        int code = HaozhumaApiClient.responseCode(root);
        return code == 0 || code == 200;
    }

    private SmsProviderException classify(JsonNode root, boolean sideEffect) {
        if (HaozhumaApiClient.isAuthenticationFailure(root)) {
            return failure(SmsProviderFailureType.AUTHENTICATION_FAILED);
        }
        int code = HaozhumaApiClient.responseCode(root);
        if (sideEffect && isInventoryUnavailable(root, code)) {
            return failure(SmsProviderFailureType.NO_STOCK);
        }
        return failure(sideEffect ? SmsProviderFailureType.OUTCOME_UNKNOWN
                : SmsProviderFailureType.INVALID_RESPONSE);
    }

    private static boolean isInventoryUnavailable(JsonNode root, int code) {
        if (code == -1) {
            return true;
        }
        String message = HaozhumaApiClient.text(root == null ? null : root.get("msg"), 256);
        if (message == null || message.isBlank()) {
            return false;
        }
        String normalized = message.toLowerCase(java.util.Locale.ROOT);
        return normalized.contains("库存") || normalized.contains("没有号码")
                || normalized.contains("无号") || normalized.contains("余额不足")
                || normalized.contains("余额不够") || normalized.contains("insufficient balance")
                || normalized.contains("insufficient funds") || normalized.contains("no stock")
                || normalized.contains("out of stock") || normalized.contains("no number");
    }

    private static boolean isWaitingMessage(String value) {
        if (value == null || value.isBlank()) return false;
        String normalized = value.toLowerCase(java.util.Locale.ROOT);
        return normalized.contains("wait") || normalized.contains("no sms")
                || normalized.contains("not received") || normalized.contains("暂无")
                || normalized.contains("暂未") || normalized.contains("未收到")
                || normalized.contains("尚未") || normalized.contains("等待");
    }

    private static boolean isAllocationMissing(String message, int code) {
        if (code == -1 && message != null) {
            String normalized = message.toLowerCase(java.util.Locale.ROOT);
            return normalized.contains("权限") || normalized.contains("号码")
                    || normalized.contains("phone") || normalized.contains("not found")
                    || normalized.contains("不存在") || normalized.contains("释放");
        }
        return false;
    }

    private static String stableMessageId(String allocationId, String sms) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(
                    (allocationId + "\u0000" + sms).getBytes(StandardCharsets.UTF_8));
            return "HZMSG-" + java.util.HexFormat.of().formatHex(digest, 0, 16);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private SmsProviderException failure(SmsProviderFailureType type) {
        return new SmsProviderException(providerCode(), type,
                type == SmsProviderFailureType.TIMEOUT
                        || type == SmsProviderFailureType.RATE_LIMITED
                        || type == SmsProviderFailureType.TEMPORARILY_UNAVAILABLE
                        ? properties.retryAfter() : null);
    }

    private record Allocation(String sid, String phone) { }
}
