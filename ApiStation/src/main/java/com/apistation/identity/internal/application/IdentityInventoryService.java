package com.apistation.identity.internal.application;

import com.apistation.auth.api.OperationAuditCommand;
import com.apistation.auth.api.OperationAuditWriter;
import com.apistation.common.api.error.BusinessException;
import com.apistation.common.api.visibility.CustomerDataVisibilityPolicy;
import com.apistation.identity.api.IdentityErrorCode;
import com.apistation.identity.internal.domain.IdentityInventory;
import com.apistation.identity.internal.domain.IdentityInventoryRepository;
import com.apistation.identity.internal.domain.IdentityInventorySearchCriteria;
import com.apistation.identity.internal.domain.IdentityProductConfig;
import com.apistation.identity.internal.domain.IdentityProductConfigRepository;
import com.apistation.identity.internal.domain.IdentityPurchase;
import com.apistation.identity.internal.domain.IdentityPurchaseRepository;
import com.apistation.identity.internal.domain.IdentityPurchaseSearchResult;
import com.apistation.message.api.ProtectedSensitiveText;
import com.apistation.message.api.SensitiveTextProtector;
import com.apistation.message.api.SensitiveTextReader;
import com.apistation.wallet.api.WalletErrorCode;
import com.apistation.wallet.api.WalletLedger;
import com.apistation.wallet.api.WalletPostingCommand;
import com.apistation.wallet.api.WalletPostingResult;
import com.apistation.wallet.api.WalletTransactionType;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
@ConditionalOnProperty(prefix = "apistation.identity", name = "enabled", havingValue = "true")
public class IdentityInventoryService {

    private static final String MODULE = "IDENTITY";

    private final IdentityExcelImportParser parser;
    private final IdentityInventoryRepository inventoryRepository;
    private final IdentityPurchaseRepository purchaseRepository;
    private final IdentityProductConfigRepository configRepository;
    private final SensitiveTextProtector protector;
    private final SensitiveTextReader reader;
    private final WalletLedger walletLedger;
    private final OperationAuditWriter audit;
    private final Clock clock;

    @Autowired
    public IdentityInventoryService(
            IdentityExcelImportParser parser,
            IdentityInventoryRepository inventoryRepository,
            IdentityPurchaseRepository purchaseRepository,
            IdentityProductConfigRepository configRepository,
            SensitiveTextProtector protector,
            SensitiveTextReader reader,
            WalletLedger walletLedger,
            OperationAuditWriter audit) {
        this(parser, inventoryRepository, purchaseRepository, configRepository, protector, reader,
                walletLedger, audit, Clock.systemDefaultZone());
    }

    public IdentityInventoryService(
            IdentityExcelImportParser parser,
            IdentityInventoryRepository inventoryRepository,
            IdentityPurchaseRepository purchaseRepository,
            IdentityProductConfigRepository configRepository,
            SensitiveTextProtector protector,
            SensitiveTextReader reader,
            WalletLedger walletLedger,
            OperationAuditWriter audit,
            Clock clock) {
        this.parser = parser;
        this.inventoryRepository = inventoryRepository;
        this.purchaseRepository = purchaseRepository;
        this.configRepository = configRepository;
        this.protector = protector;
        this.reader = reader;
        this.walletLedger = walletLedger;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional
    public IdentityImportResult importExcel(
            byte[] bytes,
            String filename,
            Long operatorId,
            String clientIp,
            String traceId) {
        if (filename == null || !filename.toLowerCase(Locale.ROOT).endsWith(".xlsx")) {
            throw new BusinessException(IdentityErrorCode.INVALID_IMPORT, "仅支持 .xlsx 文件");
        }
        List<IdentityImportRow> rows = parser.parse(bytes);
        int imported = 0;
        int skipped = 0;
        int invalid = 0;
        List<IdentityImportError> errors = new ArrayList<>();
        Set<String> fileHashes = new HashSet<>();
        for (IdentityImportRow row : rows) {
            String name = row.name() == null ? "" : row.name().strip();
            String number = normalizeIdentityNumber(row.identityNumber());
            String error = validate(name, number);
            if (error != null) {
                invalid++;
                if (errors.size() < 20) {
                    errors.add(new IdentityImportError(row.rowNumber(), error));
                }
                continue;
            }
            ProtectedSensitiveText protectedId = protector.protect(number);
            if (!fileHashes.add(protectedId.keyedHash())
                    || inventoryRepository.existsByIdentityNumberHash(protectedId.keyedHash())) {
                skipped++;
                continue;
            }
            ProtectedSensitiveText protectedName = protector.protect(name);
            try {
                inventoryRepository.saveImported(new IdentityInventory(
                        null,
                        protectedName.ciphertext(),
                        protectedName.keyVersion(),
                        protectedId.ciphertext(),
                        protectedId.keyedHash(),
                        protectedId.keyVersion(),
                        false,
                        null,
                        null,
                        LocalDateTime.now(clock)));
                imported++;
            } catch (DuplicateKeyException exception) {
                skipped++;
            }
        }
        Map<String, String> details = new LinkedHashMap<>();
        details.put("imported", String.valueOf(imported));
        details.put("skipped", String.valueOf(skipped));
        details.put("invalid", String.valueOf(invalid));
        audit.recordSuccess(new OperationAuditCommand(
                operatorId,
                "ADMIN",
                MODULE,
                "IDENTITY_IMPORT",
                "IDENTITY_INVENTORY",
                "bulk",
                details,
                clientIp,
                traceId));
        return new IdentityImportResult(imported, skipped, invalid, errors);
    }

    @Transactional
    public IdentityInventoryItem addManual(
            String name,
            String identityNumber,
            Long operatorId,
            String clientIp,
            String traceId) {
        String normalizedName = name == null ? "" : name.strip();
        String normalizedNumber = normalizeIdentityNumber(identityNumber);
        String error = validate(normalizedName, normalizedNumber);
        if (error != null) {
            throw new BusinessException(IdentityErrorCode.INVALID_QUERY, error);
        }

        ProtectedSensitiveText protectedId = protector.protect(normalizedNumber);
        if (inventoryRepository.existsByIdentityNumberHash(protectedId.keyedHash())) {
            throw new BusinessException(IdentityErrorCode.INVENTORY_DUPLICATE);
        }
        ProtectedSensitiveText protectedName = protector.protect(normalizedName);
        IdentityInventory saved;
        try {
            saved = inventoryRepository.saveImported(new IdentityInventory(
                    null,
                    protectedName.ciphertext(),
                    protectedName.keyVersion(),
                    protectedId.ciphertext(),
                    protectedId.keyedHash(),
                    protectedId.keyVersion(),
                    false,
                    null,
                    null,
                    LocalDateTime.now(clock)));
        } catch (DuplicateKeyException exception) {
            throw new BusinessException(IdentityErrorCode.INVENTORY_DUPLICATE);
        }
        audit.recordSuccess(new OperationAuditCommand(
                operatorId,
                "ADMIN",
                MODULE,
                "IDENTITY_INVENTORY_CREATE",
                "IDENTITY_INVENTORY",
                String.valueOf(saved.id()),
                Map.of("source", "MANUAL"),
                clientIp,
                traceId));
        return toItem(saved);
    }

    @Transactional
    public void deleteUnused(
            Long inventoryId,
            String reason,
            Long operatorId,
            String clientIp,
            String traceId) {
        if (inventoryId == null || inventoryId <= 0) {
            throw new BusinessException(IdentityErrorCode.INVENTORY_NOT_FOUND);
        }
        String normalizedReason = reason == null ? "" : reason.strip();
        if (normalizedReason.isEmpty() || normalizedReason.length() > 255) {
            throw new BusinessException(IdentityErrorCode.INVALID_QUERY, "删除原因不能为空且不能超过 255 个字符");
        }
        IdentityInventory item = inventoryRepository.findByIdForUpdate(inventoryId).orElse(null);
        if (item == null) {
            auditDeleteFailure(
                    inventoryId, normalizedReason, operatorId, clientIp, traceId,
                    IdentityErrorCode.INVENTORY_NOT_FOUND);
            throw new BusinessException(IdentityErrorCode.INVENTORY_NOT_FOUND);
        }
        if (item.used() || !inventoryRepository.deleteUnused(inventoryId)) {
            auditDeleteFailure(
                    inventoryId, normalizedReason, operatorId, clientIp, traceId,
                    IdentityErrorCode.INVENTORY_DELETE_CONFLICT);
            throw new BusinessException(IdentityErrorCode.INVENTORY_DELETE_CONFLICT);
        }
        audit.recordSuccess(new OperationAuditCommand(
                operatorId,
                "ADMIN",
                MODULE,
                "IDENTITY_INVENTORY_DELETE",
                "IDENTITY_INVENTORY",
                String.valueOf(inventoryId),
                Map.of("reason", normalizedReason),
                clientIp,
                traceId));
    }

    private void auditDeleteFailure(
            Long inventoryId,
            String reason,
            Long operatorId,
            String clientIp,
            String traceId,
            IdentityErrorCode errorCode) {
        audit.recordFailureSafely(new OperationAuditCommand(
                operatorId,
                "ADMIN",
                MODULE,
                "IDENTITY_INVENTORY_DELETE",
                "IDENTITY_INVENTORY",
                String.valueOf(inventoryId),
                Map.of("reason", reason, "errorCode", errorCode.code()),
                clientIp,
                traceId));
    }

    public IdentityInventoryPage search(Boolean used, int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new BusinessException(IdentityErrorCode.INVALID_QUERY);
        }
        var result = inventoryRepository.search(new IdentityInventorySearchCriteria(used, page, size));
        List<IdentityInventoryItem> items = result.items().stream().map(this::toItem).toList();
        return new IdentityInventoryPage(
                items,
                page,
                size,
                result.totalElements(),
                result.totalPages(),
                result.availableCount(),
                result.usedCount());
    }

    public IdentityProductView product() {
        IdentityProductConfig config = configRepository.get();
        IdentityInventoryPage page = search(false, 0, 1);
        return new IdentityProductView(
                config.price(), config.currency(), page.availableCount(), config.version());
    }

    @Transactional
    public IdentityProductView updatePrice(
            BigDecimal price,
            long version,
            String reason,
            Long operatorId,
            String clientIp,
            String traceId) {
        BigDecimal normalized;
        try {
            normalized = price.setScale(4, RoundingMode.UNNECESSARY);
        } catch (Exception exception) {
            throw new BusinessException(IdentityErrorCode.PRICE_INVALID);
        }
        if (normalized.signum() <= 0 || normalized.precision() > 19) {
            throw new BusinessException(IdentityErrorCode.PRICE_INVALID);
        }
        IdentityProductConfig updated = configRepository.update(normalized, "CNY", version);
        audit.recordSuccess(new OperationAuditCommand(
                operatorId,
                "ADMIN",
                MODULE,
                "IDENTITY_PRICE_UPDATE",
                "IDENTITY_PRODUCT",
                "1",
                Map.of(
                        "price", normalized.toPlainString(),
                        "reason", reason == null ? "" : reason),
                clientIp,
                traceId));
        return new IdentityProductView(
                updated.price(),
                updated.currency(),
                search(false, 0, 1).availableCount(),
                updated.version());
    }

    @Transactional
    public IdentityPurchaseItem purchase(
            Long userId,
            String idempotencyKey,
            String clientIp,
            String traceId) {
        if (idempotencyKey == null || idempotencyKey.isBlank() || idempotencyKey.length() > 128) {
            throw new BusinessException(IdentityErrorCode.PURCHASE_INVALID);
        }
        LocalDateTime now = LocalDateTime.now(clock);
        String key = idempotencyKey.strip();
        IdentityPurchase replay = purchaseRepository
                .findByUserIdAndIdempotencyKey(userId, key)
                .orElse(null);
        if (replay != null) {
            if (!CustomerDataVisibilityPolicy.isVisible(replay.purchasedAt(), null, now)) {
                throw new BusinessException(IdentityErrorCode.PURCHASE_EXPIRED);
            }
            return toPurchaseItem(replay);
        }

        IdentityProductConfig config = configRepository.get();
        IdentityInventory inventory = inventoryRepository.findFirstAvailableForUpdate()
                .orElseThrow(() -> new BusinessException(IdentityErrorCode.INVENTORY_EMPTY));
        String purchaseNo = "ID" + UUID.randomUUID().toString().replace("-", "");
        String walletKey = "identity:" + digest(key);
        try {
            WalletPostingResult freeze = walletLedger.post(new WalletPostingCommand(
                    userId,
                    config.currency(),
                    WalletTransactionType.FREEZE,
                    purchaseNo,
                    config.price(),
                    walletKey + ":freeze",
                    null,
                    "购买身份信息冻结资金"));
            WalletPostingResult debit = walletLedger.post(new WalletPostingCommand(
                    userId,
                    config.currency(),
                    WalletTransactionType.DEBIT,
                    purchaseNo,
                    config.price(),
                    walletKey + ":debit",
                    freeze.transactionNo(),
                    "购买身份信息扣款"));
            if (!inventoryRepository.markUsed(inventory.id(), userId, now)) {
                throw new BusinessException(IdentityErrorCode.PURCHASE_STATE_CONFLICT);
            }
            IdentityPurchase saved = purchaseRepository.save(new IdentityPurchase(
                    null,
                    inventory.id(),
                    userId,
                    config.price(),
                    config.currency(),
                    key,
                    freeze.transactionNo(),
                    debit.transactionNo(),
                    now));
            audit.recordSuccess(new OperationAuditCommand(
                    userId,
                    "USER",
                    MODULE,
                    "IDENTITY_PURCHASE",
                    "IDENTITY_INVENTORY",
                    String.valueOf(inventory.id()),
                    Map.of(
                            "price", config.price().toPlainString(),
                            "currency", config.currency()),
                    clientIp,
                    traceId));
            return toPurchaseItem(saved, inventory);
        } catch (BusinessException exception) {
            if (exception.errorCode() == WalletErrorCode.ACCOUNT_NOT_FOUND
                    || exception.errorCode() == WalletErrorCode.ACCOUNT_UNAVAILABLE) {
                throw new BusinessException(IdentityErrorCode.WALLET_UNAVAILABLE);
            }
            if (exception.errorCode() == WalletErrorCode.INSUFFICIENT_AVAILABLE_BALANCE) {
                throw new BusinessException(IdentityErrorCode.INSUFFICIENT_BALANCE);
            }
            throw exception;
        }
    }

    public IdentityPurchasePage purchases(Long userId, int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new BusinessException(IdentityErrorCode.INVALID_QUERY);
        }
        LocalDateTime now = LocalDateTime.now(clock);
        IdentityPurchaseSearchResult result = purchaseRepository.searchVisibleByUserId(
                userId,
                CustomerDataVisibilityPolicy.createdAfter(now),
                page,
                size);
        return new IdentityPurchasePage(
                result.items().stream().map(this::toPurchaseItem).toList(),
                page,
                size,
                result.totalElements(),
                result.totalPages());
    }

    private IdentityInventoryItem toItem(IdentityInventory item) {
        return new IdentityInventoryItem(
                item.id(),
                reader.decrypt(item.nameCiphertext(), item.nameKeyVersion()),
                reader.decrypt(item.identityNumberCiphertext(), item.identityNumberKeyVersion()),
                item.used(),
                item.usedByUserId(),
                item.usedAt(),
                item.createdAt());
    }

    private IdentityPurchaseItem toPurchaseItem(IdentityPurchase purchase) {
        return inventoryRepository.findById(purchase.inventoryId())
                .map(inventory -> toPurchaseItem(purchase, inventory))
                .orElseThrow(() -> new BusinessException(IdentityErrorCode.PURCHASE_NOT_FOUND));
    }

    private IdentityPurchaseItem toPurchaseItem(
            IdentityPurchase purchase,
            IdentityInventory inventory) {
        return new IdentityPurchaseItem(
                purchase.id(),
                inventory.id(),
                reader.decrypt(inventory.nameCiphertext(), inventory.nameKeyVersion()),
                reader.decrypt(
                        inventory.identityNumberCiphertext(),
                        inventory.identityNumberKeyVersion()),
                purchase.price(),
                purchase.currency(),
                purchase.purchasedAt(),
                CustomerDataVisibilityPolicy.deadline(purchase.purchasedAt(), null));
    }

    private static String normalizeIdentityNumber(String value) {
        return value == null ? "" : value.replaceAll("\\s+", "").toUpperCase(Locale.ROOT);
    }

    private static String validate(String name, String number) {
        if (name.isBlank() || name.length() > 64) {
            return "姓名不能为空且不能超过 64 个字符";
        }
        if (!number.matches("[0-9]{17}[0-9X]")) {
            return "身份证号格式不正确";
        }
        int[] weights = {7, 9, 10, 5, 8, 4, 2, 1, 6, 3, 7, 9, 10, 5, 8, 4, 2};
        String checks = "10X98765432";
        int sum = 0;
        for (int index = 0; index < 17; index++) {
            sum += (number.charAt(index) - '0') * weights[index];
        }
        return checks.charAt(sum % 11) == number.charAt(17)
                ? null
                : "身份证号校验码不正确";
    }

    private static String digest(String value) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder(64);
            for (byte item : hash) {
                result.append(String.format("%02x", item));
            }
            return result.toString();
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }
}
