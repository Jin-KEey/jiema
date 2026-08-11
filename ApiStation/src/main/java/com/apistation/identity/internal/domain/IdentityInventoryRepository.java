package com.apistation.identity.internal.domain;

import java.time.LocalDateTime;
import java.util.Optional;

public interface IdentityInventoryRepository {
    IdentityInventory saveImported(IdentityInventory item);
    boolean existsByIdentityNumberHash(String hash);
    Optional<IdentityInventory> findFirstAvailableForUpdate();
    Optional<IdentityInventory> findById(Long id);
    Optional<IdentityInventory> findByIdForUpdate(Long id);
    IdentityInventorySearchResult search(IdentityInventorySearchCriteria criteria);
    boolean markUsed(Long id, Long userId, LocalDateTime usedAt);
    boolean deleteUnused(Long id);
}
