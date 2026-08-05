import { mount } from "@vue/test-utils";
import { describe, expect, it } from "vitest";

import ApiClientCreateDialog from "./ApiClientCreateDialog.vue";

describe("ApiClientCreateDialog", () => {
  it("clears the current password on validation failure and after emitting one request", async () => {
    const wrapper = mount(ApiClientCreateDialog, { props: { open: true, error: null } });
    await wrapper.get("#api-client-current-password").setValue("Fixture9!");
    await wrapper.get("form").trigger("submit");
    expect(wrapper.emitted("submit")).toBeUndefined();
    expect((wrapper.get("#api-client-current-password").element as HTMLInputElement).value).toBe("");

    await wrapper.get("#api-client-name").setValue("合成客户端");
    await wrapper.get("#api-client-current-password").setValue("Fixture9!");
    await wrapper.get("form").trigger("submit");
    expect(wrapper.emitted("submit")?.[0]?.[0]).toEqual({
      clientName: "合成客户端",
      rateLimitPerMinute: 60,
      currentPassword: "Fixture9!",
    });
    expect((wrapper.get("#api-client-current-password").element as HTMLInputElement).value).toBe("");
  });
});
