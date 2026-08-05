import { describe, expect, it } from "vitest";

import { formatMoney, formatShanghaiDateTime } from "./format";

describe("lossless display formatters", () => {
  it("formats four-place decimal strings without floating point conversion", () => {
    expect(formatMoney("123456789012345.6789", "cny")).toBe(
      "123,456,789,012,345.6789 CNY",
    );
    expect(formatMoney("0.1000", "USD")).toBe("0.10 USD");
    expect(formatMoney("invalid", "USD")).toBe("—");
  });

  it("treats timezone-free backend values as Asia/Shanghai wall time", () => {
    expect(formatShanghaiDateTime("2026-08-04T09:08:07.123456")).toBe(
      "2026-08-04 09:08:07 (UTC+8)",
    );
    expect(formatShanghaiDateTime("2026-08-04T01:08:07Z")).toBe(
      "2026-08-04 09:08:07 (UTC+8)",
    );
    expect(formatShanghaiDateTime(null)).toBe("—");
  });
});
