package com.apistation.auth.api;

import jakarta.servlet.Filter;

/**
 * Supplies an application filter that must run after the authenticated user session is refreshed.
 */
public interface AuthenticatedRequestFilterProvider {

    Filter authenticatedRequestFilter();
}
