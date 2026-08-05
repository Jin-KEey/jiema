-- ApiStation Flyway migration 9
-- P6-001 API client secret protection. Do not modify after execution.

ALTER TABLE `api_client`
    ADD COLUMN `secret_ciphertext` VARCHAR(1024) NULL
        COMMENT 'API Secret 的 AES-256-GCM 密文，不保存明文' AFTER `secret_hash`,
    ADD COLUMN `secret_key_version` VARCHAR(64) NULL
        COMMENT '保护密文所用主密钥版本' AFTER `secret_ciphertext`,
    ADD COLUMN `secret_rotated_at` DATETIME(3) NULL
        COMMENT 'Secret 最近生成或重置时间' AFTER `secret_key_version`;

