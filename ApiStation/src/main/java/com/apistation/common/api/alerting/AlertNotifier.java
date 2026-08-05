package com.apistation.common.api.alerting;

/**
 * 可由部署方替换的通知端口。实现不得把通知失败传播到业务链路。
 */
@FunctionalInterface
public interface AlertNotifier {

    void send(AlertNotification notification);
}
