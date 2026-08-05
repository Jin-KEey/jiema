import { afterEach, vi } from "vitest";

import { clearCsrfToken } from "@/api/csrf-vault";

Object.defineProperty(window, "scrollTo", {
  configurable: true,
  value: vi.fn(),
  writable: true,
});

afterEach(() => {
  clearCsrfToken();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
  document.body.innerHTML = "";
});
