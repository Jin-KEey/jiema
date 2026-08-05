package com.apistation.common.api.alerting;

/**
 * 固定告警目录。说明和信号来源均为代码内白名单，不接受请求或业务标识。
 */
public enum AlertCode {
    PROVIDER_CONSECUTIVE_FAILURES(
            AlertSeverity.WARNING,
            "短信供应商连续失败",
            "apistation.provider.call 的非成功增量"),
    MYSQL_UNAVAILABLE(
            AlertSeverity.CRITICAL,
            "MySQL 依赖不可用",
            "Actuator db 健康贡献项"),
    REDIS_UNAVAILABLE(
            AlertSeverity.CRITICAL,
            "Redis 依赖不可用",
            "Actuator redis 健康贡献项"),
    TRAFFIC_PROTECTION_UNAVAILABLE(
            AlertSeverity.CRITICAL,
            "开放接口或风控保护依赖不可用",
            "apistation.risk.unavailable 与 OpenAPI 503 指标增量"),
    ORDER_FUNDS_ANOMALY(
            AlertSeverity.CRITICAL,
            "订单终态或资金操作异常",
            "失败订单终态与资金操作指标增量"),
    BATCH_JOB_FAILURE(
            AlertSeverity.WARNING,
            "批任务处理失败",
            "apistation.jobs.items 的 FAILED/ERROR 增量"),
    TRAFFIC_REJECTION_SURGE(
            AlertSeverity.WARNING,
            "接口拒绝量突增",
            "风控与 OpenAPI 429 指标增量");

    private final AlertSeverity severity;
    private final String summary;
    private final String signalSource;

    AlertCode(AlertSeverity severity, String summary, String signalSource) {
        this.severity = severity;
        this.summary = summary;
        this.signalSource = signalSource;
    }

    public AlertSeverity severity() {
        return severity;
    }

    public String summary() {
        return summary;
    }

    public String signalSource() {
        return signalSource;
    }
}
