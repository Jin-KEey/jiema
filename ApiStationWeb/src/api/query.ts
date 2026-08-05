import type { PageQuery, QueryValue } from "./types";

export function apiPathSegment(value: string): string {
  const normalized = value.trim();
  if (!normalized) {
    throw new TypeError("路径参数不能为空。");
  }
  return encodeURIComponent(normalized);
}

export function withQuery(
  path: string,
  query: Readonly<Record<string, QueryValue>>,
): string {
  const search = new URLSearchParams();

  for (const [key, value] of Object.entries(query)) {
    if (value === undefined || value === null) {
      continue;
    }
    if (Array.isArray(value)) {
      for (const item of value) {
        append(search, key, item);
      }
      continue;
    }
    append(search, key, value as string | number | boolean);
  }

  const encoded = search.toString();
  return encoded ? `${path}?${encoded}` : path;
}

export function normalizedPageQuery(
  query: PageQuery = {},
): Required<PageQuery> {
  const page = query.page ?? 0;
  const size = query.size ?? 20;
  if (!Number.isSafeInteger(page) || page < 0) {
    throw new RangeError("页码必须是非负安全整数。");
  }
  if (!Number.isSafeInteger(size) || size < 1 || size > 100) {
    throw new RangeError("每页数量必须是 1 到 100 的安全整数。");
  }
  return { page, size };
}

export function apiPageToUi(page: string): number {
  if (!/^\d+$/.test(page)) {
    throw new TypeError("服务端页码格式无效。");
  }
  const parsed = Number(page);
  if (!Number.isSafeInteger(parsed)) {
    throw new RangeError("服务端页码超出前端安全范围。");
  }
  return parsed + 1;
}

export function uiPageToApi(page: number): number {
  if (!Number.isSafeInteger(page) || page < 1) {
    throw new RangeError("界面页码必须是正安全整数。");
  }
  return page - 1;
}

function append(
  search: URLSearchParams,
  key: string,
  value: string | number | boolean,
): void {
  const encoded = typeof value === "string" ? value.trim() : String(value);
  if (encoded) {
    search.append(key, encoded);
  }
}
