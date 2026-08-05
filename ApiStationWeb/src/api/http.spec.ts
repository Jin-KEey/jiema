import { beforeEach, describe, expect, it, vi } from "vitest";

import { writeCsrfToken } from "./csrf-vault";
import { ApplicationError } from "./errors";
import { apiRequest } from "./http";
import { setSessionExpiredHandler } from "./session-events";

const fetchMock = vi.fn<typeof fetch>();

function response(
  body: string,
  status = 200,
  headers: Record<string, string> = {},
): Response {
  return new Response(body, {
    status,
    headers: { "Content-Type": "application/json", ...headers },
  });
}

beforeEach(() => {
  fetchMock.mockReset();
  vi.stubGlobal("fetch", fetchMock);
});

describe("apiRequest", () => {
  it("uses same-origin credentials and preserves large JSON numbers", async () => {
    fetchMock.mockResolvedValueOnce(
      response(
        '{"success":true,"code":"COMMON_SUCCESS","message":"成功","data":{"id":9223372036854775807},"errors":[],"timestamp":"2026-08-04T00:00:00Z"}',
      ),
    );

    const result = await apiRequest<{ id: string }>("/api/auth/me");

    expect(result.id).toBe("9223372036854775807");
    expect(fetchMock).toHaveBeenCalledOnce();
    const [url, init] = fetchMock.mock.calls[0] ?? [];
    expect(url).toBe("/api/auth/me");
    expect(init?.credentials).toBe("include");
    expect(new Headers(init?.headers).get("X-Request-Id")).toMatch(
      /^[A-Za-z0-9._:-]{1,64}$/,
    );
  });

  it("adds the dynamic CSRF header to unsafe website requests", async () => {
    writeCsrfToken({ headerName: "X-CSRF-TOKEN", token: "test-token" });
    fetchMock.mockResolvedValueOnce(
      response(
        '{"success":true,"code":"COMMON_SUCCESS","message":"成功","data":null,"errors":[],"timestamp":"2026-08-04T00:00:00Z"}',
      ),
    );

    await apiRequest<null>("/api/auth/password", {
      method: "PUT",
      json: { currentPassword: "not-a-real-value", newPassword: "not-a-real-value" },
    });

    const init = fetchMock.mock.calls[0]?.[1];
    expect(new Headers(init?.headers).get("X-CSRF-TOKEN")).toBe("test-token");
    expect(init?.credentials).toBe("include");
  });

  it("fails closed when an unsafe request has no CSRF token", async () => {
    await expect(
      apiRequest("/api/auth/logout", { method: "POST" }),
    ).rejects.toMatchObject({ code: "CLIENT_CSRF_REQUIRED" });
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it("only permits login and registration to opt out of CSRF", async () => {
    await expect(
      apiRequest("/api/auth/password", { method: "PUT", csrf: false }),
    ).rejects.toMatchObject({ code: "CLIENT_CSRF_BYPASS_FORBIDDEN" });
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it("prevents browser code from calling the HMAC OpenAPI", async () => {
    for (const url of ["/open-api/v1/ping", "/open-api\\v1/ping"]) {
      await expect(apiRequest(url)).rejects.toMatchObject({
        code: "CLIENT_OPENAPI_FORBIDDEN",
      });
    }
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it("rejects paths that browser URL normalization would make cross-origin", async () => {
    for (const url of [
      "/\\\\evil.example/path",
      "/\t/evil.example/path",
      "/\n/evil.example/path",
    ]) {
      await expect(apiRequest(url)).rejects.toMatchObject({
        code: "CLIENT_ABSOLUTE_URL_FORBIDDEN",
      });
    }
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it("maps field errors and correlation metadata without exposing a raw body", async () => {
    fetchMock.mockResolvedValueOnce(
      response(
        '{"success":false,"code":"COMMON_VALIDATION_FAILED","message":"参数校验失败","data":null,"errors":[{"field":"username","message":"用户名格式不正确"}],"timestamp":"2026-08-04T00:00:00Z"}',
        400,
        { "X-Request-Id": "request-safe-1", "Retry-After": "5" },
      ),
    );

    const error = await apiRequest("/api/auth/register").catch(
      (caught: unknown) => caught,
    );

    expect(error).toBeInstanceOf(ApplicationError);
    expect(error).toMatchObject({
      status: 400,
      code: "COMMON_VALIDATION_FAILED",
      requestId: "request-safe-1",
      retryAfter: "5",
    });
    expect((error as ApplicationError).fieldMessage("username")).toBe(
      "用户名格式不正确",
    );
  });

  it("maps the website risk 429 contract to safe retry guidance", async () => {
    fetchMock.mockResolvedValueOnce(
      response(
        '{"success":false,"code":"RISK_RATE_LIMIT_EXCEEDED","message":"raw dependency detail","data":null,"errors":[],"timestamp":"2026-08-04T00:00:00Z"}',
        429,
        { "Retry-After": "9" },
      ),
    );

    await expect(apiRequest("/api/products")).rejects.toMatchObject({
      status: 429,
      code: "RISK_RATE_LIMIT_EXCEEDED",
      message: "请求过于频繁，请稍后重试。",
      retryAfter: "9",
    });
  });

  it("notifies the session boundary on a 401 response", async () => {
    const expired = vi.fn();
    setSessionExpiredHandler(expired);
    fetchMock.mockResolvedValueOnce(
      response(
        '{"success":false,"code":"COMMON_UNAUTHORIZED","message":"请重新登录","data":null,"errors":[],"timestamp":"2026-08-04T00:00:00Z"}',
        401,
      ),
    );

    await expect(apiRequest("/api/auth/me")).rejects.toMatchObject({
      status: 401,
      code: "COMMON_UNAUTHORIZED",
    });
    expect(expired).toHaveBeenCalledOnce();
  });

  it("converts transport failures to a stable safe error", async () => {
    fetchMock.mockRejectedValueOnce(new Error("raw transport details"));

    await expect(apiRequest("/api/auth/me")).rejects.toMatchObject({
      status: 0,
      code: "NETWORK_UNAVAILABLE",
      message: "无法连接服务，请检查网络后重试。",
    });
  });
});
