package com.apistation.identity.internal.application;

import java.time.LocalDateTime;

public record IdentityInventoryItem(Long id, String name, String identityNumber, boolean used, Long usedByUserId, LocalDateTime usedAt, LocalDateTime createdAt) { }
