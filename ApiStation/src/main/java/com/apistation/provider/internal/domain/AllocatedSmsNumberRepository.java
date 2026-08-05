package com.apistation.provider.internal.domain;

import java.util.Optional;

public interface AllocatedSmsNumberRepository {

    Optional<AllocatedSmsNumber> findByOrderIdForUpdate(Long orderId);

    AllocatedSmsNumber save(AllocatedSmsNumber number);
}
