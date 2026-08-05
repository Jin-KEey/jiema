package com.apistation.auth.internal.infrastructure;

import com.apistation.auth.internal.domain.User;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

@Service
class DatabaseUserDetailsService implements UserDetailsService {

    private final JpaUserRepository jpaUserRepository;
    private final JpaRoleRepository jpaRoleRepository;

    DatabaseUserDetailsService(
            JpaUserRepository jpaUserRepository,
            JpaRoleRepository jpaRoleRepository) {
        this.jpaUserRepository = jpaUserRepository;
        this.jpaRoleRepository = jpaRoleRepository;
    }

    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        User user = jpaUserRepository.findByUsernameAndDeletedFalse(username)
                .orElseThrow(() -> new UsernameNotFoundException("User not found"));
        boolean locked = user.status() == User.UserStatus.LOCKED
                && (user.lockedUntil() == null || user.lockedUntil().isAfter(LocalDateTime.now()));
        boolean disabled = user.status() == User.UserStatus.DISABLED
                || user.status() == User.UserStatus.PENDING;
        var authorities = jpaRoleRepository.findActiveRoleCodesByUserId(user.id()).stream()
                .map(role -> new SimpleGrantedAuthority("ROLE_" + role))
                .toList();
        return org.springframework.security.core.userdetails.User
                .withUsername(user.username())
                .password(user.passwordHash())
                .authorities(authorities)
                .accountLocked(locked)
                .disabled(disabled)
                .build();
    }
}
