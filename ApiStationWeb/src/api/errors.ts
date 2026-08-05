import type { ApiErrorDetail, ApiResponse } from "./types";

const USER_MESSAGES: Readonly<Record<string, string>> = Object.freeze({
  COMMON_INVALID_REQUEST: "请求内容不正确，请检查后重试。",
  COMMON_VALIDATION_FAILED: "部分内容需要修正。",
  COMMON_UNAUTHORIZED: "登录已失效，请重新登录。",
  COMMON_FORBIDDEN: "你没有执行此操作的权限。",
  COMMON_RESOURCE_NOT_FOUND: "请求的内容不存在或不可访问。",
  COMMON_CONFLICT: "数据已发生变化，请刷新后重试。",
  COMMON_INTERNAL_ERROR: "服务暂时无法处理请求，请稍后重试。",
  AUTH_LOGIN_FAILED: "用户名或密码不正确。",
  AUTH_ACCOUNT_UNAVAILABLE: "当前账号不可用，请联系管理员。",
  AUTH_USERNAME_ALREADY_EXISTS: "该用户名已被使用。",
  AUTH_CURRENT_PASSWORD_INCORRECT: "当前密码不正确。",
  AUTH_PASSWORD_POLICY_VIOLATION: "新密码不符合安全要求。",
  AUTH_PASSWORD_REUSE_NOT_ALLOWED: "新密码不能与近期使用过的密码相同。",
  WALLET_ACCOUNT_NOT_FOUND: "钱包账户不存在或不可访问。",
  WALLET_ACCOUNT_UNAVAILABLE: "当前钱包账户不可进行资金操作。",
  WALLET_BALANCE_LIMIT_EXCEEDED: "充值后余额将超过系统支持范围。",
  WALLET_RECHARGE_NOT_FOUND: "充值单不存在或不可访问。",
  WALLET_INVALID_RECHARGE_REQUEST: "充值内容不正确，请检查金额和币种。",
  WALLET_RECHARGE_IDEMPOTENCY_CONFLICT:
    "本次充值标识已用于不同请求，请关闭窗口后重新发起。",
  WALLET_TRANSACTION_NOT_FOUND: "资金流水不存在或不可访问。",
  OPENAPI_API_CLIENT_NOT_FOUND: "API Client 不存在或不属于当前用户。",
  OPENAPI_API_CLIENT_STATE_CONFLICT: "API Client 已发生变化，已重新读取最新数据。",
  OPENAPI_INVALID_API_CLIENT_TRANSITION: "当前状态不允许执行该 API Client 操作。",
  OPENAPI_INVALID_API_CLIENT_REQUEST: "API Client 内容不正确，请检查后重试。",
  OPENAPI_INVALID_API_CLIENT_QUERY: "API Client 查询条件不正确。",
  PRODUCT_COUNTRY_CODE_ALREADY_EXISTS: "国家或地区编码已存在。",
  PRODUCT_COUNTRY_NOT_FOUND: "国家或地区不存在。",
  PRODUCT_COUNTRY_STATE_CONFLICT: "国家或地区已被其他操作修改。",
  PRODUCT_INVALID_COUNTRY_STATUS_TRANSITION: "不允许进行该国家或地区状态变更。",
  PRODUCT_COUNTRY_IN_USE: "国家或地区已被 SKU 引用，不能删除。",
  PRODUCT_SERVICE_CODE_ALREADY_EXISTS: "服务项目编码已存在。",
  PRODUCT_SERVICE_NOT_FOUND: "服务项目不存在。",
  PRODUCT_SERVICE_STATE_CONFLICT: "服务项目已被其他操作修改。",
  PRODUCT_INVALID_SERVICE_STATUS_TRANSITION: "不允许进行该服务项目状态变更。",
  PRODUCT_SERVICE_IN_USE: "服务项目已被 SKU 引用，不能删除。",
  PRODUCT_SKU_CODE_ALREADY_EXISTS: "SKU 编码已存在。",
  PRODUCT_SKU_DIMENSION_ALREADY_EXISTS: "相同国家、服务、运营商和币种的 SKU 已存在。",
  PRODUCT_SKU_NOT_FOUND: "商品 SKU 不存在。",
  PRODUCT_SKU_STATE_CONFLICT: "商品 SKU 已被其他操作修改。",
  PRODUCT_INVALID_SKU_STATUS_TRANSITION: "不允许进行该 SKU 状态变更。",
  PRODUCT_SKU_IN_USE: "商品 SKU 已被订单引用，不能删除。",
  PRODUCT_COUNTRY_NOT_AVAILABLE: "所选国家或地区当前不可用。",
  PRODUCT_SERVICE_NOT_AVAILABLE: "所选服务项目当前不可用。",
  WALLET_ACCOUNT_STATE_CONFLICT: "钱包账户已被其他操作修改。",
  WALLET_INVALID_ACCOUNT_STATUS_TRANSITION: "不允许进行该钱包账户状态变更。",
  RISK_RULE_NOT_FOUND: "风控规则不存在。",
  RISK_RULE_CODE_ALREADY_EXISTS: "风控规则编码已存在。",
  RISK_RULE_STATE_CONFLICT: "风控规则已被其他操作修改。",
  RISK_INVALID_RULE_REQUEST: "限流规则内容不正确。",
  RISK_INVALID_RULE_QUERY: "风控查询条件不正确。",
  RISK_INVALID_RULE_TRANSITION: "不允许进行该风控规则状态变更。",
  RISK_INVALID_BLACKLIST_REQUEST: "黑名单规则内容或主体不正确。",
  RISK_EVENT_NOT_FOUND: "风险事件不存在。",
  RISK_INVALID_EVENT_TRANSITION: "该风险事件已处置或不允许当前操作。",
  RISK_RATE_LIMIT_EXCEEDED: "请求过于频繁，请稍后重试。",
  RISK_CONTROL_UNAVAILABLE: "风控依赖暂时不可用。",
  AUTH_INVALID_AUDIT_QUERY: "审计查询条件不正确。",
});

interface ApplicationErrorOptions {
  status: number;
  code: string;
  message?: string;
  fieldErrors?: ApiErrorDetail[];
  requestId?: string | null;
  retryAfter?: string | null;
}

export class ApplicationError extends Error {
  readonly status: number;
  readonly code: string;
  readonly fieldErrors: ReadonlyArray<ApiErrorDetail>;
  readonly requestId: string | null;
  readonly retryAfter: string | null;

  constructor(options: ApplicationErrorOptions) {
    const safeMessage =
      USER_MESSAGES[options.code] ??
      options.message ??
      "请求未成功，请稍后重试。";
    super(safeMessage);
    this.name = "ApplicationError";
    this.status = options.status;
    this.code = options.code;
    this.fieldErrors = Object.freeze([...(options.fieldErrors ?? [])]);
    this.requestId = options.requestId ?? null;
    this.retryAfter = options.retryAfter ?? null;
  }

  fieldMessage(field: string): string | null {
    return this.fieldErrors.find((item) => item.field === field)?.message ?? null;
  }
}

export function applicationErrorFromResponse(
  response: Response,
  payload: ApiResponse<unknown> | null,
): ApplicationError {
  const code = payload?.code || `HTTP_${response.status}`;
  return new ApplicationError({
    status: response.status,
    code,
    message: payload?.message,
    fieldErrors: payload?.errors,
    requestId: response.headers.get("X-Request-Id"),
    retryAfter: response.headers.get("Retry-After"),
  });
}

export function isApplicationError(error: unknown): error is ApplicationError {
  return error instanceof ApplicationError;
}

export function isUnknownMutationResult(error: unknown): boolean {
  return !isApplicationError(error) || error.status === 0 || error.status >= 500;
}

export function isOptimisticConflict(error: unknown): boolean {
  return isApplicationError(error) && error.status === 409 &&
    (error.code === "COMMON_CONFLICT" || error.code.endsWith("_STATE_CONFLICT"));
}

export function userMessageFor(error: unknown): string {
  if (isApplicationError(error)) {
    return error.message;
  }
  return "发生了意外错误，请稍后重试。";
}
