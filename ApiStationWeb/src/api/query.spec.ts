import { describe, expect, it } from "vitest";

import {
  apiPageToUi,
  apiPathSegment,
  normalizedPageQuery,
  uiPageToApi,
  withQuery,
} from "./query";

describe("API query helpers", () => {
  it("removes empty values and encodes controlled query parameters", () => {
    expect(
      withQuery("/api/orders", {
        keyword: "  合成 条件  ",
        status: "",
        userId: undefined,
        page: 0,
        size: 20,
      }),
    ).toBe("/api/orders?keyword=%E5%90%88%E6%88%90+%E6%9D%A1%E4%BB%B6&page=0&size=20");
  });

  it("encodes path segments and rejects blank identifiers", () => {
    expect(apiPathSegment(" order/fixture ")).toBe("order%2Ffixture");
    expect(() => apiPathSegment("  ")).toThrow("路径参数不能为空");
  });

  it("converts between zero-based API pages and one-based UI pages", () => {
    expect(apiPageToUi("0")).toBe(1);
    expect(uiPageToApi(3)).toBe(2);
    expect(normalizedPageQuery()).toEqual({ page: 0, size: 20 });
    expect(() => normalizedPageQuery({ page: -1 })).toThrow();
    expect(() => normalizedPageQuery({ size: 101 })).toThrow();
  });
});
