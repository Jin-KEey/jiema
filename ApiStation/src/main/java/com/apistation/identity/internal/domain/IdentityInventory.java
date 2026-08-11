package com.apistation.identity.internal.domain;

import java.time.LocalDateTime;

public record IdentityInventory(
        Long id,
        String nameCiphertext,
        String nameKeyVersion,
        String identityNumberCiphertext,
        String identityNumberHash,
        String identityNumberKeyVersion,
        boolean used,
        Long usedByUserId,
        LocalDateTime usedAt,
        LocalDateTime createdAt) {
}
