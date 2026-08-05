-- ApiStation Flyway migration 10
-- Add explicit key versions for encrypted phone numbers and SMS payloads.

ALTER TABLE `sms_number`
    ADD COLUMN `phone_number_key_version` VARCHAR(64) NOT NULL DEFAULT 'v1'
        COMMENT '号码密文使用的消息保护密钥版本'
        AFTER `phone_number_ciphertext`;

ALTER TABLE `sms_message`
    ADD COLUMN `content_key_version` VARCHAR(64) NOT NULL DEFAULT 'v1'
        COMMENT '短信正文密文使用的消息保护密钥版本'
        AFTER `content_ciphertext`,
    ADD COLUMN `verification_code_key_version` VARCHAR(64) NULL
        COMMENT '验证码密文使用的消息保护密钥版本'
        AFTER `verification_code_ciphertext`;
