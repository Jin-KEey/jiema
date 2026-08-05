package com.apistation.wallet.internal.application;

import com.apistation.wallet.api.WalletTransactionReference;
import com.apistation.wallet.api.WalletTransactionReferenceReader;
import com.apistation.wallet.internal.domain.WalletTransaction;
import com.apistation.wallet.internal.domain.WalletTransactionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Service
public class WalletTransactionReferenceReaderService implements WalletTransactionReferenceReader {

    private final WalletTransactionRepository transactionRepository;

    public WalletTransactionReferenceReaderService(
            WalletTransactionRepository transactionRepository) {
        this.transactionRepository = transactionRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<WalletTransactionReference> findByUserIdAndIdempotencyKey(
            Long userId,
            String idempotencyKey) {
        if (userId == null || userId <= 0
                || idempotencyKey == null || idempotencyKey.isBlank()) {
            return Optional.empty();
        }
        String normalizedKey = idempotencyKey.strip();
        if (normalizedKey.length() > 128) {
            return Optional.empty();
        }
        return transactionRepository.findByUserIdAndIdempotencyKey(userId, normalizedKey)
                .map(WalletTransactionReferenceReaderService::toReference);
    }

    private static WalletTransactionReference toReference(WalletTransaction transaction) {
        return new WalletTransactionReference(
                transaction.transactionNo(),
                transaction.userId(),
                transaction.accountId(),
                transaction.type(),
                transaction.bizNo(),
                transaction.amount(),
                transaction.currency(),
                transaction.idempotencyKey(),
                transaction.referenceTransactionNo());
    }
}
