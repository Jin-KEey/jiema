package com.apistation.message.api;

/** 在数据库事务外对敏感文本执行认证加密和带密钥摘要。 */
public interface SensitiveTextProtector {

    ProtectedSensitiveText protect(String plaintext);
}
