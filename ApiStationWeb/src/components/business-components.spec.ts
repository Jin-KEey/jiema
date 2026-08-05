import { mount } from "@vue/test-utils";
import { defineComponent, ref } from "vue";
import { describe, expect, it, vi } from "vitest";

import DangerConfirmDialog from "./DangerConfirmDialog.vue";
import DateTimeText from "./DateTimeText.vue";
import JsonDetailViewer from "./JsonDetailViewer.vue";
import MoneyText from "./MoneyText.vue";
import OneTimeSecretDialog from "./OneTimeSecretDialog.vue";
import OptimisticEditDialog from "./OptimisticEditDialog.vue";
import PagedTable from "./PagedTable.vue";
import StatusTag from "./StatusTag.vue";

describe("business display components", () => {
  it("renders money, local time, and known or unknown statuses safely", () => {
    expect(
      mount(MoneyText, {
        props: { amount: "123456789012345.6789", currency: "CNY" },
      }).text(),
    ).toBe("123,456,789,012,345.6789 CNY");
    expect(
      mount(DateTimeText, {
        props: { value: "2026-08-04T09:08:07" },
      }).text(),
    ).toBe("2026-08-04 09:08:07 (UTC+8)");
    expect(mount(StatusTag, { props: { status: "COMPLETED" } }).text()).toBe(
      "已完成",
    );
    expect(
      mount(StatusTag, { props: { status: "<img onerror=fixture>" } }).text(),
    ).toBe("未知状态");
  });

  it("renders an accessible paged table and emits zero-based page changes", async () => {
    const wrapper = mount(PagedTable, {
      props: {
        caption: "合成商品",
        items: [{ id: "1", name: "合成商品 A" }],
        page: "0",
        totalElements: "21",
        totalPages: "2",
      },
      slots: {
        header: "<tr><th>名称</th></tr>",
        row: '<td class="fixture-row">合成商品 A</td>',
      },
    });

    expect(wrapper.get("caption").text()).toBe("合成商品");
    expect(wrapper.get(".fixture-row").text()).toBe("合成商品 A");
    await wrapper.findAll("button")[1]?.trigger("click");
    expect(wrapper.emitted("pageChange")).toEqual([[1]]);
  });

  it("requires and trims a reason for dangerous operations", async () => {
    const wrapper = mount(DangerConfirmDialog, {
      props: {
        open: true,
        title: "取消合成订单",
        description: "该操作会改变订单状态。",
      },
    });
    const buttons = wrapper.findAll("button");
    expect(buttons[1]?.attributes("disabled")).toBeDefined();
    await wrapper.get("textarea").setValue("  合成取消原因  ");
    await buttons[1]?.trigger("click");
    expect(wrapper.emitted("confirm")).toEqual([["合成取消原因"]]);
  });

  it("blocks stale optimistic submissions until a refresh", async () => {
    const wrapper = mount(OptimisticEditDialog, {
      props: {
        open: true,
        title: "编辑合成记录",
        version: "9223372036854775807",
        conflict: true,
      },
    });
    const submit = wrapper.findAll("button").at(-1);
    expect(submit?.attributes("disabled")).toBeDefined();
    await wrapper.findAll("button")[1]?.trigger("click");
    expect(wrapper.emitted("refresh")).toHaveLength(1);
    expect(wrapper.emitted("submit")).toBeUndefined();
  });

  it("clears a one-time value immediately when the dialog closes", async () => {
    const wrapper = mount(OneTimeSecretDialog);
    const exposed = wrapper.vm as unknown as {
      show(details: {
        clientName: string;
        clientId: string;
        clientSecret: string;
      }): void;
    };
    exposed.show({
      clientName: "合成客户端",
      clientId: "client_fixture_001",
      clientSecret: "synthetic-one-time-value-for-tests",
    });
    await wrapper.vm.$nextTick();
    expect(wrapper.get("textarea").element.value).not.toContain("synthetic");
    await wrapper.findAll("button").find((button) => button.text() === "显示 Secret")?.trigger("click");
    expect(wrapper.get("textarea").element.value).toBe("synthetic-one-time-value-for-tests");

    await wrapper.findAll("button").at(-1)?.trigger("click");
    expect(wrapper.find("textarea").exists()).toBe(false);
    expect(wrapper.emitted("close")).toHaveLength(1);
  });

  it("escapes JSON detail text and degrades invalid JSON safely", () => {
    const xss = '<img src=x onerror="fixture">';
    const wrapper = mount(JsonDetailViewer, {
      props: { value: JSON.stringify({ detail: xss }) },
    });
    expect(wrapper.text()).toContain('onerror=\\"fixture\\"');
    expect(wrapper.find("img").exists()).toBe(false);

    const invalid = mount(JsonDetailViewer, { props: { value: "{" } });
    expect(invalid.text()).toBe("详情格式不可用");
  });
});

describe("one-time clipboard boundary", () => {
  it("copies only after an explicit user action", async () => {
    const writeText = vi.fn().mockResolvedValue(undefined);
    Object.defineProperty(navigator, "clipboard", {
      configurable: true,
      value: { writeText },
    });
    const host = defineComponent({
      components: { OneTimeSecretDialog },
      setup() {
        const dialog = ref<InstanceType<typeof OneTimeSecretDialog> | null>(null);
        return { dialog };
      },
      template: '<OneTimeSecretDialog ref="dialog" />',
    });
    const wrapper = mount(host);
    wrapper.vm.dialog?.show({
      clientName: "合成客户端",
      clientId: "client_fixture_001",
      clientSecret: "synthetic-copy-value",
    });
    await wrapper.vm.$nextTick();
    expect(writeText).not.toHaveBeenCalled();
    await wrapper.findAll("button").find((button) => button.text() === "复制 Secret")?.trigger("click");
    expect(writeText).toHaveBeenCalledWith("synthetic-copy-value");
  });

  it("reports a clipboard rejection without exposing the secret in the message", async () => {
    Object.defineProperty(navigator, "clipboard", {
      configurable: true,
      value: { writeText: vi.fn().mockRejectedValue(new Error("synthetic-copy-value")) },
    });
    const wrapper = mount(OneTimeSecretDialog);
    (wrapper.vm as unknown as { show(details: { clientName: string; clientId: string; clientSecret: string }): void }).show({
      clientName: "合成客户端",
      clientId: "client_fixture_001",
      clientSecret: "synthetic-copy-value",
    });
    await wrapper.vm.$nextTick();
    await wrapper.findAll("button").find((button) => button.text() === "复制 Secret")?.trigger("click");
    await wrapper.vm.$nextTick();
    expect(wrapper.text()).toContain("无法访问剪贴板");
    expect(wrapper.text()).not.toContain("synthetic-copy-value");
  });
});
