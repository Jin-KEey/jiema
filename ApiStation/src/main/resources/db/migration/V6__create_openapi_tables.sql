-- ApiStation Flyway migration 6
-- Generated from ApiStation.sql; do not edit after execution in a shared environment.

-- 6. 开放 API、请求审计和幂等
-- ============================================================================

CREATE TABLE `api_client` (
    `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    `client_id` VARCHAR(64) NOT NULL COMMENT '公开客户端 ID',
    `user_id` BIGINT UNSIGNED NOT NULL COMMENT '所属用户',
    `client_name` VARCHAR(128) NOT NULL,
    `secret_hash` VARCHAR(255) NOT NULL COMMENT 'Secret 哈希，不保存明文 Secret',
    `ip_whitelist_json` JSON NULL COMMENT 'IP 白名单',
    `rate_limit_per_minute` INT UNSIGNED NOT NULL DEFAULT 60,
    `status` VARCHAR(32) NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE/DISABLED/EXPIRED',
    `last_used_at` DATETIME(3) NULL,
    `expires_at` DATETIME(3) NULL,
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 0,
    `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    `updated_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_api_client_id` (`client_id`),
    KEY `idx_api_client_user_status` (`user_id`, `status`),
    CONSTRAINT `fk_api_client_user`
        FOREIGN KEY (`user_id`) REFERENCES `sys_user` (`id`) ON DELETE RESTRICT,
    CONSTRAINT `ck_api_client_rate_limit` CHECK (`rate_limit_per_minute` > 0)
) ENGINE=InnoDB COMMENT='开放 API 客户端';

CREATE TABLE `api_request_log` (
    `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    `trace_id` VARCHAR(64) NOT NULL,
    `request_id` VARCHAR(128) NULL COMMENT '客户端请求 ID',
    `api_client_id` BIGINT UNSIGNED NULL,
    `user_id` BIGINT UNSIGNED NULL,
    `idempotency_key` VARCHAR(128) NULL,
    `http_method` VARCHAR(16) NOT NULL,
    `request_path` VARCHAR(512) NOT NULL,
    `client_ip` VARCHAR(64) NULL,
    `http_status` INT NOT NULL,
    `business_code` VARCHAR(64) NULL,
    `success` BIT NOT NULL DEFAULT b'0',
    `duration_ms` BIGINT UNSIGNED NULL,
    `request_hash` CHAR(64) NULL COMMENT '请求内容哈希，不记录敏感原文',
    `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_api_request_trace` (`trace_id`),
    KEY `idx_api_request_client_time` (`api_client_id`, `created_at`),
    KEY `idx_api_request_user_time` (`user_id`, `created_at`),
    KEY `idx_api_request_path_time` (`request_path`, `created_at`),
    KEY `idx_api_request_success_time` (`success`, `created_at`),
    CONSTRAINT `fk_api_request_client`
        FOREIGN KEY (`api_client_id`) REFERENCES `api_client` (`id`) ON DELETE SET NULL,
    CONSTRAINT `fk_api_request_user`
        FOREIGN KEY (`user_id`) REFERENCES `sys_user` (`id`) ON DELETE SET NULL
) ENGINE=InnoDB COMMENT='开放 API 调用日志';

CREATE TABLE `biz_idempotency_record` (
    `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    `scope` VARCHAR(64) NOT NULL COMMENT '幂等作用域，例如 CREATE_ORDER',
    `owner_id` VARCHAR(64) NOT NULL COMMENT '用户 ID 或客户端 ID',
    `idempotency_key` VARCHAR(128) NOT NULL,
    `request_hash` CHAR(64) NOT NULL COMMENT '用于判断同一幂等键是否改变请求',
    `biz_type` VARCHAR(64) NULL,
    `biz_id` BIGINT UNSIGNED NULL,
    `biz_no` VARCHAR(64) NULL,
    `status` VARCHAR(32) NOT NULL DEFAULT 'PROCESSING' COMMENT 'PROCESSING/SUCCESS/FAILED',
    `response_code` VARCHAR(64) NULL,
    `response_summary_json` JSON NULL COMMENT '不含敏感字段的响应摘要',
    `expires_at` DATETIME(3) NOT NULL,
    `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    `updated_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_biz_idempotency_scope_owner_key` (`scope`, `owner_id`, `idempotency_key`),
    KEY `idx_biz_idempotency_expire` (`expires_at`),
    KEY `idx_biz_idempotency_biz` (`biz_type`, `biz_no`)
) ENGINE=InnoDB COMMENT='通用业务幂等记录';

-- ============================================================================
