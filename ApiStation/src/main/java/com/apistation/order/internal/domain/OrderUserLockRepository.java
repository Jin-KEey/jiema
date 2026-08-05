package com.apistation.order.internal.domain;

public interface OrderUserLockRepository {

    boolean lockUser(Long userId);
}
