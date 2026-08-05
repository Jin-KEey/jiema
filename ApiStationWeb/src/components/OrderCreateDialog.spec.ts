import { mount } from "@vue/test-utils";
import { describe, expect, it, vi } from "vitest";

import type { ProductItem } from "@/api/catalog";

import OrderCreateDialog from "./OrderCreateDialog.vue";

describe("OrderCreateDialog", () => {
  it("reuses one idempotency key for explicit retries and rotates it for a new action", async () => {
    vi.spyOn(crypto, "randomUUID")
      .mockReturnValueOnce("00000000-0000-4000-8000-000000000001")
      .mockReturnValueOnce("00000000-0000-4000-8000-000000000002");
    const wrapper = mount(OrderCreateDialog, {
      props: { open: true, product: product() },
    });
    const submit = () =>
      wrapper.get(".dialog-card__actions .button--primary").trigger("click");

    await submit();
    await wrapper.setProps({ uncertain: true });
    await submit();

    const firstAction = wrapper.emitted("submit") ?? [];
    expect(firstAction).toHaveLength(2);
    expect(firstAction[0]?.[0]).toEqual(firstAction[1]?.[0]);
    expect(firstAction[0]?.[0]).toMatchObject({
      skuId: "900000000000000002",
      idempotencyKey: "web-order-00000000-0000-4000-8000-000000000001",
    });

    await wrapper.setProps({ open: false });
    await wrapper.setProps({ open: true, uncertain: false });
    await submit();
    expect(wrapper.emitted("submit")?.[2]?.[0]).toMatchObject({
      idempotencyKey: "web-order-00000000-0000-4000-8000-000000000002",
    });
  });
});

function product(): ProductItem {
  return {
    id: "900000000000000002",
    skuCode: "SKU_SYNTHETIC_CN",
    countryId: "900000000000000003",
    countryCode: "CN",
    countryName: "合成国家",
    serviceId: "900000000000000004",
    serviceCode: "FIXTURE",
    serviceName: "合成服务",
    operatorCode: null,
    salePrice: "1.2300",
    currency: "CNY",
    validitySeconds: "600",
    dailyLimitPerUser: "3",
  };
}
