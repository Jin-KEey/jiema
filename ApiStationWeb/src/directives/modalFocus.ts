import type { ObjectDirective } from "vue";

const FOCUSABLE_SELECTOR = [
  "a[href]",
  "button:not([disabled])",
  "input:not([disabled])",
  "select:not([disabled])",
  "textarea:not([disabled])",
  '[tabindex]:not([tabindex="-1"])',
].join(",");

interface ModalFocusState {
  previousFocus: HTMLElement | null;
  keydown: (event: KeyboardEvent) => void;
}

const states = new WeakMap<HTMLElement, ModalFocusState>();

function focusableElements(dialog: HTMLElement): HTMLElement[] {
  return Array.from(dialog.querySelectorAll<HTMLElement>(FOCUSABLE_SELECTOR)).filter(
    (element) => !element.hidden && element.getAttribute("aria-hidden") !== "true",
  );
}

function focusInitialElement(dialog: HTMLElement): void {
  const preferred = dialog.querySelector<HTMLElement>("[autofocus]");
  const first = preferred ?? focusableElements(dialog)[0] ?? dialog;
  first.focus({ preventScroll: true });
}

function closeFromKeyboard(dialog: HTMLElement): void {
  const closeControl = dialog.querySelector<HTMLButtonElement>(
    "[data-dialog-close]:not([disabled])",
  );
  closeControl?.click();
}

function trapTab(dialog: HTMLElement, event: KeyboardEvent): void {
  const focusable = focusableElements(dialog);
  if (!focusable.length) {
    event.preventDefault();
    dialog.focus({ preventScroll: true });
    return;
  }

  const first = focusable[0]!;
  const last = focusable.at(-1)!;
  const active = document.activeElement;
  if (event.shiftKey && (active === first || !dialog.contains(active))) {
    event.preventDefault();
    last.focus({ preventScroll: true });
  } else if (!event.shiftKey && (active === last || !dialog.contains(active))) {
    event.preventDefault();
    first.focus({ preventScroll: true });
  }
}

export const modalFocusDirective: ObjectDirective<HTMLElement> = {
  mounted(dialog) {
    const previousFocus =
      document.activeElement instanceof HTMLElement
        ? document.activeElement
        : null;
    dialog.tabIndex = -1;

    const keydown = (event: KeyboardEvent): void => {
      if (event.key === "Escape") {
        event.preventDefault();
        closeFromKeyboard(dialog);
      } else if (event.key === "Tab") {
        trapTab(dialog, event);
      }
    };

    states.set(dialog, { previousFocus, keydown });
    dialog.addEventListener("keydown", keydown);
    queueMicrotask(() => {
      if (dialog.isConnected) {
        focusInitialElement(dialog);
      }
    });
  },
  unmounted(dialog) {
    const state = states.get(dialog);
    if (!state) {
      return;
    }
    dialog.removeEventListener("keydown", state.keydown);
    states.delete(dialog);
    queueMicrotask(() => {
      const anotherModal = document.querySelector<HTMLElement>(
        '[role="dialog"][aria-modal="true"]',
      );
      if (!anotherModal && state.previousFocus?.isConnected) {
        state.previousFocus.focus({ preventScroll: true });
      }
    });
  },
};
