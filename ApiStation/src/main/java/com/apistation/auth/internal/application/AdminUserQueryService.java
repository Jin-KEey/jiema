package com.apistation.auth.internal.application;

import com.apistation.auth.api.AuthErrorCode;
import com.apistation.auth.internal.domain.LoginAuditRepository;
import com.apistation.auth.internal.domain.User;
import com.apistation.auth.internal.domain.UserRepository;
import com.apistation.auth.internal.domain.UserSearchCriteria;
import com.apistation.common.api.error.BusinessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminUserQueryService {

    private final UserRepository userRepository;
    private final LoginAuditRepository loginAuditRepository;

    public AdminUserQueryService(
            UserRepository userRepository,
            LoginAuditRepository loginAuditRepository) {
        this.userRepository = userRepository;
        this.loginAuditRepository = loginAuditRepository;
    }

    @Transactional(readOnly = true)
    public AdminUserPage search(AdminUserQuery query) {
        validatePage(query.page(), query.size());
        String keyword = normalizeKeyword(query.keyword());
        if (query.createdFrom() != null && query.createdTo() != null
                && query.createdFrom().isAfter(query.createdTo())) {
            throw invalidQuery();
        }
        var result = userRepository.searchUsers(new UserSearchCriteria(
                keyword,
                query.status() == null ? null : User.UserStatus.valueOf(query.status().name()),
                query.createdFrom(),
                query.createdTo()), query.page(), query.size());
        return new AdminUserPage(
                result.items().stream().map(this::toItem).toList(),
                query.page(),
                query.size(),
                result.totalElements(),
                result.totalPages());
    }

    @Transactional(readOnly = true)
    public AdminUserItem get(Long userId) {
        return toItem(requireVisibleUser(userId));
    }

    @Transactional(readOnly = true)
    public AdminUserLoginAuditPage loginAudits(Long userId, int page, int size) {
        requireVisibleUser(userId);
        validatePage(page, size);
        var result = loginAuditRepository.searchByUserId(userId, page, size);
        return new AdminUserLoginAuditPage(
                result.items().stream().map(AdminUserLoginAuditItem::from).toList(),
                page,
                size,
                result.totalElements(),
                result.totalPages());
    }

    private AdminUserItem toItem(User user) {
        return AdminUserItem.from(user, userRepository.findActiveRoleCodes(user.id()));
    }

    private User requireVisibleUser(Long userId) {
        if (userId == null || userId <= 0) {
            throw invalidQuery();
        }
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(AuthErrorCode.USER_NOT_FOUND));
        if (user.userType() == User.UserType.SYSTEM) {
            throw new BusinessException(AuthErrorCode.USER_NOT_FOUND);
        }
        return user;
    }

    private static void validatePage(int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw invalidQuery();
        }
    }

    private static String normalizeKeyword(String keyword) {
        if (keyword == null || keyword.isBlank()) {
            return null;
        }
        String normalized = keyword.strip();
        if (normalized.length() > 128) {
            throw invalidQuery();
        }
        return normalized;
    }

    private static BusinessException invalidQuery() {
        return new BusinessException(AuthErrorCode.INVALID_USER_QUERY);
    }
}
