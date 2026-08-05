import { flushPromises, mount } from "@vue/test-utils";
import { defineComponent, ref } from "vue";
import { describe, expect, it } from "vitest";

import { modalFocusDirective } from "./modalFocus";

const Harness = defineComponent({
  setup() {
    const open = ref(false);
    const pending = ref(false);
    return { open, pending };
  },
  template: `
    <button id="opener" type="button" @click="open = true">打开</button>
    <section
      v-if="open"
      v-modal-focus
      role="dialog"
      aria-modal="true"
      aria-label="测试弹窗"
    >
      <input id="first-control" aria-label="第一个控件" />
      <button
        id="close-control"
        type="button"
        data-dialog-close
        :disabled="pending"
        @click="open = false"
      >关闭</button>
    </section>
  `,
});

async function settleFocus(): Promise<void> {
  await flushPromises();
  await Promise.resolve();
}

describe("modalFocusDirective", () => {
  it("traps keyboard focus, closes on Escape and restores the opener", async () => {
    const wrapper = mount(Harness, {
      attachTo: document.body,
      global: { directives: { modalFocus: modalFocusDirective } },
    });
    const opener = wrapper.get<HTMLButtonElement>("#opener");

    opener.element.focus();
    await opener.trigger("click");
    await settleFocus();
    expect(document.activeElement?.id).toBe("first-control");

    wrapper.get<HTMLButtonElement>("#close-control").element.focus();
    await wrapper.get('[role="dialog"]').trigger("keydown", { key: "Tab" });
    expect(document.activeElement?.id).toBe("first-control");

    await wrapper.get('[role="dialog"]').trigger("keydown", {
      key: "Tab",
      shiftKey: true,
    });
    expect(document.activeElement?.id).toBe("close-control");

    await wrapper.get('[role="dialog"]').trigger("keydown", { key: "Escape" });
    await settleFocus();
    expect(wrapper.find('[role="dialog"]').exists()).toBe(false);
    expect(document.activeElement).toBe(opener.element);
    wrapper.unmount();
  });

  it("does not bypass a disabled close control while an action is pending", async () => {
    const wrapper = mount(Harness, {
      attachTo: document.body,
      global: { directives: { modalFocus: modalFocusDirective } },
    });
    await wrapper.get("#opener").trigger("click");
    wrapper.vm.pending = true;
    await wrapper.vm.$nextTick();

    await wrapper.get('[role="dialog"]').trigger("keydown", { key: "Escape" });

    expect(wrapper.find('[role="dialog"]').exists()).toBe(true);
    wrapper.unmount();
  });
});
