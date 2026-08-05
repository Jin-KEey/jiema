import { mount } from "@vue/test-utils";
import { describe, expect, it } from "vitest";

import type { ApiClientItem } from "@/api/api-client";

import ApiClientActionDialog from "./ApiClientActionDialog.vue";

describe("ApiClientActionDialog", () => {
  it("keeps the backend pre-deduplication limit and clears the password after submit", async () => {
    const wrapper = mount(ApiClientActionDialog, {
      props: { open: true, mode: "whitelist", client: client(), error: null },
    });
    await wrapper.get("#api-client-whitelist").setValue(
      Array.from({ length: 65 }, () => "203.0.113.1").join("\n"),
    );
    await wrapper.get("#api-client-action-reason").setValue("  合成白名单更新  ");
    await wrapper.get("#api-client-action-password").setValue("Fixture9!");
    await wrapper.get("form").trigger("submit");
    expect(wrapper.emitted("submit")).toBeUndefined();
    expect(wrapper.text()).toContain("最多 64 项");
    expect((wrapper.get("#api-client-action-password").element as HTMLInputElement).value).toBe("");

    await wrapper.get("#api-client-whitelist").setValue(" 203.0.113.0/24 \n\n2001:DB8::1");
    await wrapper.get("#api-client-action-password").setValue("Fixture9!");
    await wrapper.get("form").trigger("submit");
    expect(wrapper.emitted("submit")?.[0]?.[0]).toEqual({
      version: "9223372036854775807",
      reason: "合成白名单更新",
      currentPassword: "Fixture9!",
      ipWhitelist: ["203.0.113.0/24", "2001:DB8::1"],
    });
    expect((wrapper.get("#api-client-action-password").element as HTMLInputElement).value).toBe("");
  });

  it("requires a future expiration when reactivating an expired client", async () => {
    const wrapper = mount(ApiClientActionDialog, {
      props: { open: true, mode: "reset", client: client("EXPIRED"), error: null },
    });
    await wrapper.get("#api-client-action-reason").setValue("合成轮换");
    await wrapper.get("#api-client-action-password").setValue("Fixture9!");
    await wrapper.get("form").trigger("submit");
    expect(wrapper.emitted("submit")).toBeUndefined();
    expect(wrapper.text()).toContain("已过期 Client 必须设置新时间");
  });
});

function client(status: ApiClientItem["status"] = "ACTIVE"): ApiClientItem {
  return {
    id: "9223372036854775806",
    clientId: "client_fixture_001",
    clientName: "合成客户端",
    rateLimitPerMinute: "60",
    status,
    lastUsedAt: null,
    expiresAt: status === "EXPIRED" ? "2026-08-01T00:00:00" : null,
    secretRotatedAt: "2026-08-04T12:00:00",
    ipWhitelist: ["203.0.113.0/24"],
    version: "9223372036854775807",
    createdAt: "2026-08-04T12:00:00",
    updatedAt: "2026-08-04T12:00:00",
  };
}
