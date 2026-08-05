package com.apistation.auth.internal.infrastructure;

import org.springframework.data.jpa.repository.JpaRepository;

interface JpaUserRoleRepository extends JpaRepository<UserRoleJpaEntity, Long> {
}
