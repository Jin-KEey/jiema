package com.apistation.risk.api;

import com.apistation.common.api.error.ErrorCode;

public enum RiskErrorCode implements ErrorCode {

    RULE_NOT_FOUND("RISK_RULE_NOT_FOUND", "风控规则不存在", 404),
    RULE_CODE_ALREADY_EXISTS("RISK_RULE_CODE_ALREADY_EXISTS", "风控规则编码已存在", 409),
    RULE_STATE_CONFLICT("RISK_RULE_STATE_CONFLICT", "风控规则数据已发生变化，请刷新后重试", 409),
    INVALID_RULE_REQUEST("RISK_INVALID_RULE_REQUEST", "风控规则参数不合法", 400),
    INVALID_RULE_QUERY("RISK_INVALID_RULE_QUERY", "风控查询参数不合法", 400),
    INVALID_RULE_TRANSITION("RISK_INVALID_RULE_TRANSITION", "不允许进行该风控规则状态变更", 409),
    INVALID_BLACKLIST_REQUEST("RISK_INVALID_BLACKLIST_REQUEST", "黑名单规则参数不合法", 400),
    EVENT_NOT_FOUND("RISK_EVENT_NOT_FOUND", "风险事件不存在", 404),
    INVALID_EVENT_TRANSITION("RISK_INVALID_EVENT_TRANSITION", "不允许进行该风险事件状态变更", 409),
    RATE_LIMIT_EXCEEDED("RISK_RATE_LIMIT_EXCEEDED", "请求频率超出风控限制", 429),
    BLACKLISTED("RISK_BLACKLISTED", "请求命中风控黑名单", 403),
    CONTROL_UNAVAILABLE("RISK_CONTROL_UNAVAILABLE", "风控服务暂时不可用", 503);

    private final String code;
    private final String defaultMessage;
    private final int httpStatus;

    RiskErrorCode(String code, String defaultMessage, int httpStatus) {
        this.code = code;
        this.defaultMessage = defaultMessage;
        this.httpStatus = httpStatus;
    }

    @Override
    public String code() {
        return code;
    }

    @Override
    public String defaultMessage() {
        return defaultMessage;
    }

    @Override
    public int httpStatus() {
        return httpStatus;
    }
}
