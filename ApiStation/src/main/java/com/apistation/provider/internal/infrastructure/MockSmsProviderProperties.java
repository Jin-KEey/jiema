package com.apistation.provider.internal.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/** 仅供开发和测试环境使用的 Mock 短信配置。 */
@ConfigurationProperties(prefix = "apistation.provider.mock")
public record MockSmsProviderProperties(
        Duration messageDelay,
        String messageTemplate,
        String verificationCode,
        MockSmsProviderScenario scenario,
        Duration retryAfter
) {

    static final Duration DEFAULT_MESSAGE_DELAY = Duration.ofSeconds(2);
    static final String DEFAULT_MESSAGE_TEMPLATE = "您的验证码是 {code}";
    static final String DEFAULT_VERIFICATION_CODE = "123456";
    static final Duration DEFAULT_RETRY_AFTER = Duration.ofSeconds(1);

    private static final Duration MAX_MESSAGE_DELAY = Duration.ofMinutes(20);
    private static final int MAX_TEMPLATE_LENGTH = 2048;

    public MockSmsProviderProperties {
        messageDelay = messageDelay == null ? DEFAULT_MESSAGE_DELAY : messageDelay;
        messageTemplate = messageTemplate == null ? DEFAULT_MESSAGE_TEMPLATE : messageTemplate;
        verificationCode = verificationCode == null ? DEFAULT_VERIFICATION_CODE : verificationCode.trim();
        scenario = scenario == null ? MockSmsProviderScenario.SUCCESS : scenario;
        retryAfter = retryAfter == null ? DEFAULT_RETRY_AFTER : retryAfter;

        if (messageDelay.isNegative() || messageDelay.compareTo(MAX_MESSAGE_DELAY) >= 0) {
            throw new IllegalArgumentException("messageDelay 必须大于等于 0 且小于 20 分钟");
        }
        if (messageTemplate.isBlank() || messageTemplate.length() > MAX_TEMPLATE_LENGTH) {
            throw new IllegalArgumentException("messageTemplate 不能为空且长度不能超过 2048");
        }
        if (!messageTemplate.contains("{code}")) {
            throw new IllegalArgumentException("messageTemplate 必须包含 {code} 占位符");
        }
        if (!verificationCode.matches("[0-9]{4,10}")) {
            throw new IllegalArgumentException("verificationCode 必须是 4 到 10 位数字");
        }
        if (messageTemplate.replace("{code}", verificationCode).length() > 4096) {
            throw new IllegalArgumentException("渲染后的短信内容长度不能超过 4096");
        }
        if (retryAfter.isZero() || retryAfter.isNegative() || retryAfter.compareTo(Duration.ofMinutes(1)) > 0) {
            throw new IllegalArgumentException("retryAfter 必须大于 0 且不超过 1 分钟");
        }
    }

    String renderMessage() {
        return messageTemplate.replace("{code}", verificationCode);
    }

    @Override
    public String toString() {
        return "MockSmsProviderProperties[messageDelay=" + messageDelay
                + ", messageTemplate=***, verificationCode=***"
                + ", scenario=" + scenario
                + ", retryAfter=" + retryAfter + "]";
    }
}
