package com.apistation.auth.internal.infrastructure;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.List;

interface JpaRoleRepository extends JpaRepository<RoleJpaEntity, Long> {

    Optional<RoleJpaEntity> findByRoleCodeAndStatus(String roleCode, String status);

    @Query(value = """
            select r.role_code
            from sys_role r
            join sys_user_role ur on ur.role_id = r.id
            where ur.user_id = ?1 and r.status = 'ACTIVE'
            order by r.role_code
            """, nativeQuery = true)
    List<String> findActiveRoleCodesByUserId(Long userId);
}
