import { apiRequest } from "./http";

export interface CurrentUser {
  id: string;
  username: string;
  nickname: string | null;
  roles: string[];
}

export interface CsrfTokenResponse {
  headerName: string;
  parameterName: string;
  token: string;
}

export interface RegistrationResult {
  id: string;
  username: string;
  nickname: string | null;
  status: string;
  createdAt: string;
}

export interface LoginRequest {
  username: string;
  password: string;
}

export interface RegistrationRequest extends LoginRequest {
  nickname?: string;
}

export interface PasswordChangeRequest {
  currentPassword: string;
  newPassword: string;
}

export function login(request: LoginRequest): Promise<CurrentUser> {
  return apiRequest<CurrentUser>("/api/auth/login", {
    method: "POST",
    json: request,
    csrf: false,
  });
}

export function register(
  request: RegistrationRequest,
): Promise<RegistrationResult> {
  return apiRequest<RegistrationResult>("/api/auth/register", {
    method: "POST",
    json: request,
    csrf: false,
  });
}

export function currentUser(): Promise<CurrentUser> {
  return apiRequest<CurrentUser>("/api/auth/me");
}

export function fetchCsrfToken(): Promise<CsrfTokenResponse> {
  return apiRequest<CsrfTokenResponse>("/api/auth/csrf");
}

export function logout(): Promise<null> {
  return apiRequest<null>("/api/auth/logout", { method: "POST" });
}

export function changePassword(request: PasswordChangeRequest): Promise<null> {
  return apiRequest<null>("/api/auth/password", {
    method: "PUT",
    json: request,
  });
}
