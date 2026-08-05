import { mount } from "@vue/test-utils";
import { describe, expect, it, vi } from "vitest";

import type { WalletAccountItem } from "@/api/wallet";

import TestRechargeDialog from "./TestRechargeDialog.vue";

describe("TestRechargeDialog", () => {
  it("reuses one idempotency key for an explicit retry and rotates it for a new action", async () => {
    vi.spyOn(crypto, "randomUUID")
      .mockReturnValueOnce("00000000-0000-4000-8000-000000000021")
      .mockReturnValueOnce("00000000-0000-4000-8000-000000000022");
    const wrapper = mount(TestRechargeDialog, {
      props: { open: true, accounts: [account()] },
    });

    await wrapper.get("#recharge-amount").setValue("1.2300");
    await wrapper.get("form").trigger("submit");
    await wrapper.setProps({ uncertain: true });
    await wrapper.get("form").trigger("submit");

    const firstAction = wrapper.emitted("submit") ?? [];
    expect(firstAction).toHaveLength(2);
    expect(firstAction[0]?.[0]).toEqual(firstAction[1]?.[0]);
    expect(firstAction[0]?.[0]).toMatchObject({
      currency: "CNY",
      amount: "1.2300",
      idempotencyKey: "web-recharge-00000000-0000-4000-8000-000000000021",
    });

    await wrapper.setProps({ open: false });
    await wrapper.setProps({ open: true, uncertain: false });
    await wrapper.get("#recharge-amount").setValue("2.0000");
    await wrapper.get("form").trigger("submit");
    expect(wrapper.emitted("submit")?.[2]?.[0]).toMatchObject({
      idempotencyKey: "web-recharge-00000000-0000-4000-8000-000000000022",
    });
  });
});

function account(): WalletAccountItem {
  return {
    id: "900000000000000010",
    userId: "900000000000000001",
    currency: "CNY",
    availableBalance: "10.0000",
    frozenBalance: "0.0000",
    status: "ACTIVE",
    version: "0",
    createdAt: "2026-08-05T09:00:00",
    updatedAt: "2026-08-05T09:00:00",
  };
}
