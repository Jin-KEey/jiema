package com.apistation.auth.api;

/**
 * Narrow authentication contract for high-risk operations that must confirm the
 * authenticated user's current password immediately before a state change.
 */
public interface CurrentPasswordVerifier {

    void verify(Long userId, String currentPassword);
}
