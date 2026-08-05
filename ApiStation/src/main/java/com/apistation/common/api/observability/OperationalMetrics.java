package com.apistation.common.api.observability;

import java.time.Duration;

/**
 * 跨模块低基数运行指标契约。调用方只能传稳定分类值，禁止传用户、订单、IP、请求 ID 或原始异常文本。
 */
public interface OperationalMetrics {

    void recordOrderCreation(
            String channel, String outcome, String reason, Duration duration);

    void recordOrderTerminal(String status, String trigger);

    void recordOrderFunds(String operation, String outcome);

    void recordProviderCall(
            String provider, String operation, String outcome, Duration duration);

    void recordNumberAllocation(
            String provider, String outcome, Duration duration);

    void recordMessageArrival(
            String provider, String outcome, Duration duration);

    void recordRiskRejection(String type);

    void recordRiskUnavailable();

    void recordOpenApiRequest(String outcome, String code, Duration duration);

    void recordJobItems(String job, String outcome, long count);

    static OperationalMetrics noop() {
        return NoopOperationalMetrics.INSTANCE;
    }

    enum NoopOperationalMetrics implements OperationalMetrics {
        INSTANCE;

        @Override
        public void recordOrderCreation(
                String channel, String outcome, String reason, Duration duration) {
        }

        @Override
        public void recordOrderTerminal(String status, String trigger) {
        }

        @Override
        public void recordOrderFunds(String operation, String outcome) {
        }

        @Override
        public void recordProviderCall(
                String provider, String operation, String outcome, Duration duration) {
        }

        @Override
        public void recordNumberAllocation(
                String provider, String outcome, Duration duration) {
        }

        @Override
        public void recordMessageArrival(
                String provider, String outcome, Duration duration) {
        }

        @Override
        public void recordRiskRejection(String type) {
        }

        @Override
        public void recordRiskUnavailable() {
        }

        @Override
        public void recordOpenApiRequest(String outcome, String code, Duration duration) {
        }

        @Override
        public void recordJobItems(String job, String outcome, long count) {
        }
    }
}
