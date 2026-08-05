-- ApiStation Flyway migration 5
-- Generated from ApiStation.sql; do not edit after execution in a shared environment.

-- 5. 短信订单、号码、消息和供应商调用
-- ============================================================================

CREATE TABLE `sms_order` (
    `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    `order_no` VARCHAR(64) NOT NULL COMMENT '平台订单号',
    `user_id` BIGINT UNSIGNED NOT NULL,
    `product_sku_id` BIGINT UNSIGNED NOT NULL,
    `country_code_snapshot` VARCHAR(8) NOT NULL,
    `service_code_snapshot` VARCHAR(64) NOT NULL,
    `sku_name_snapshot` VARCHAR(255) NOT NULL,
    `sale_price` DECIMAL(19,4) NOT NULL,
    `provider_cost` DECIMAL(19,4) NULL COMMENT '最终供应商成本',
    `currency` CHAR(3) NOT NULL DEFAULT 'CNY',
    `status` VARCHAR(32) NOT NULL DEFAULT 'CREATED' COMMENT 'CREATED/ALLOCATING/NUMBER_ALLOCATED/WAITING_MESSAGE/MESSAGE_RECEIVED/COMPLETED/CANCELLED/EXPIRED/FAILED/REFUNDED',
    `idempotency_key` VARCHAR(128) NOT NULL,
    `current_provider_id` BIGINT UNSIGNED NULL,
    `failure_code` VARCHAR(64) NULL,
    `failure_message` VARCHAR(512) NULL,
    `client_ip` VARCHAR(64) NULL,
    `allocated_at` DATETIME(3) NULL,
    `message_received_at` DATETIME(3) NULL,
    `completed_at` DATETIME(3) NULL,
    `cancelled_at` DATETIME(3) NULL,
    `expires_at` DATETIME(3) NULL,
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '订单并发更新乐观锁',
    `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    `updated_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_sms_order_no` (`order_no`),
    UNIQUE KEY `uk_sms_order_idempotency` (`user_id`, `idempotency_key`),
    KEY `idx_sms_order_user_time` (`user_id`, `created_at`),
    KEY `idx_sms_order_status_expire` (`status`, `expires_at`),
    KEY `idx_sms_order_sku_status` (`product_sku_id`, `status`),
    KEY `idx_sms_order_provider_status` (`current_provider_id`, `status`),
    CONSTRAINT `fk_sms_order_user`
        FOREIGN KEY (`user_id`) REFERENCES `sys_user` (`id`) ON DELETE RESTRICT,
    CONSTRAINT `fk_sms_order_sku`
        FOREIGN KEY (`product_sku_id`) REFERENCES `product_sku` (`id`) ON DELETE RESTRICT,
    CONSTRAINT `fk_sms_order_provider`
        FOREIGN KEY (`current_provider_id`) REFERENCES `provider` (`id`) ON DELETE SET NULL,
    CONSTRAINT `ck_sms_order_sale_price` CHECK (`sale_price` >= 0),
    CONSTRAINT `ck_sms_order_provider_cost` CHECK (`provider_cost` IS NULL OR `provider_cost` >= 0)
) ENGINE=InnoDB COMMENT='短信服务订单';

CREATE TABLE `sms_order_status_log` (
    `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    `order_id` BIGINT UNSIGNED NOT NULL,
    `order_no` VARCHAR(64) NOT NULL,
    `from_status` VARCHAR(32) NULL,
    `to_status` VARCHAR(32) NOT NULL,
    `reason_code` VARCHAR(64) NULL,
    `reason_message` VARCHAR(512) NULL,
    `operator_type` VARCHAR(32) NOT NULL DEFAULT 'SYSTEM' COMMENT 'USER/ADMIN/SYSTEM/PROVIDER',
    `operator_id` BIGINT UNSIGNED NULL,
    `trace_id` VARCHAR(64) NULL,
    `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`id`),
    KEY `idx_sms_order_status_order_time` (`order_id`, `created_at`),
    KEY `idx_sms_order_status_to_time` (`to_status`, `created_at`),
    CONSTRAINT `fk_sms_order_status_order`
        FOREIGN KEY (`order_id`) REFERENCES `sms_order` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB COMMENT='订单状态变化历史';

CREATE TABLE `sms_order_provider_attempt` (
    `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    `attempt_no` VARCHAR(64) NOT NULL,
    `order_id` BIGINT UNSIGNED NOT NULL,
    `provider_id` BIGINT UNSIGNED NOT NULL,
    `provider_mapping_id` BIGINT UNSIGNED NULL,
    `sequence_no` INT UNSIGNED NOT NULL COMMENT '本订单第几次供应商尝试',
    `external_order_id` VARCHAR(128) NULL,
    `request_id` VARCHAR(128) NULL,
    `provider_cost` DECIMAL(19,4) NULL,
    `status` VARCHAR(32) NOT NULL DEFAULT 'CREATED' COMMENT 'CREATED/REQUESTING/SUCCESS/FAILED/CANCELLED/TIMEOUT',
    `error_code` VARCHAR(64) NULL,
    `error_message` VARCHAR(512) NULL,
    `started_at` DATETIME(3) NULL,
    `finished_at` DATETIME(3) NULL,
    `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    `updated_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_sms_provider_attempt_no` (`attempt_no`),
    UNIQUE KEY `uk_sms_provider_attempt_sequence` (`order_id`, `sequence_no`),
    KEY `idx_sms_provider_attempt_external` (`provider_id`, `external_order_id`),
    KEY `idx_sms_provider_attempt_status_time` (`status`, `created_at`),
    CONSTRAINT `fk_sms_provider_attempt_order`
        FOREIGN KEY (`order_id`) REFERENCES `sms_order` (`id`) ON DELETE CASCADE,
    CONSTRAINT `fk_sms_provider_attempt_provider`
        FOREIGN KEY (`provider_id`) REFERENCES `provider` (`id`) ON DELETE RESTRICT,
    CONSTRAINT `fk_sms_provider_attempt_mapping`
        FOREIGN KEY (`provider_mapping_id`) REFERENCES `provider_product_mapping` (`id`) ON DELETE SET NULL,
    CONSTRAINT `ck_sms_provider_attempt_cost` CHECK (`provider_cost` IS NULL OR `provider_cost` >= 0)
) ENGINE=InnoDB COMMENT='订单供应商分配尝试记录';

CREATE TABLE `sms_number` (
    `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    `order_id` BIGINT UNSIGNED NOT NULL,
    `provider_id` BIGINT UNSIGNED NOT NULL,
    `provider_attempt_id` BIGINT UNSIGNED NULL,
    `country_code` VARCHAR(8) NOT NULL,
    `phone_number_ciphertext` TEXT NOT NULL COMMENT '应用层加密后的完整号码',
    `phone_number_masked` VARCHAR(64) NOT NULL COMMENT '脱敏号码',
    `phone_number_hash` CHAR(64) NOT NULL COMMENT '规范化号码哈希',
    `external_number_id` VARCHAR(128) NULL,
    `status` VARCHAR(32) NOT NULL DEFAULT 'ALLOCATED' COMMENT 'ALLOCATED/ACTIVE/RELEASED/BLACKLISTED/EXPIRED',
    `allocated_at` DATETIME(3) NOT NULL,
    `expires_at` DATETIME(3) NOT NULL,
    `released_at` DATETIME(3) NULL,
    `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    `updated_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_sms_number_order` (`order_id`),
    UNIQUE KEY `uk_sms_number_provider_external` (`provider_id`, `external_number_id`),
    KEY `idx_sms_number_hash_status` (`phone_number_hash`, `status`),
    KEY `idx_sms_number_status_expire` (`status`, `expires_at`),
    CONSTRAINT `fk_sms_number_order`
        FOREIGN KEY (`order_id`) REFERENCES `sms_order` (`id`) ON DELETE CASCADE,
    CONSTRAINT `fk_sms_number_provider`
        FOREIGN KEY (`provider_id`) REFERENCES `provider` (`id`) ON DELETE RESTRICT,
    CONSTRAINT `fk_sms_number_attempt`
        FOREIGN KEY (`provider_attempt_id`) REFERENCES `sms_order_provider_attempt` (`id`) ON DELETE SET NULL,
    CONSTRAINT `ck_sms_number_expiry` CHECK (`expires_at` > `allocated_at`)
) ENGINE=InnoDB COMMENT='订单分配号码';

CREATE TABLE `sms_message` (
    `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    `order_id` BIGINT UNSIGNED NOT NULL,
    `number_id` BIGINT UNSIGNED NOT NULL,
    `provider_id` BIGINT UNSIGNED NOT NULL,
    `external_message_id` VARCHAR(128) NULL,
    `dedup_key` CHAR(64) NOT NULL COMMENT '应用生成的消息去重键',
    `content_ciphertext` TEXT NOT NULL COMMENT '应用层加密后的短信正文',
    `content_masked` VARCHAR(512) NULL COMMENT '用于审计展示的脱敏摘要',
    `content_hash` CHAR(64) NOT NULL COMMENT '正文哈希',
    `verification_code_ciphertext` TEXT NULL COMMENT '应用层加密后的验证码',
    `verification_code_masked` VARCHAR(32) NULL COMMENT '脱敏验证码',
    `received_at` DATETIME(3) NOT NULL,
    `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_sms_message_dedup` (`dedup_key`),
    UNIQUE KEY `uk_sms_message_provider_external` (`provider_id`, `external_message_id`),
    KEY `idx_sms_message_order_time` (`order_id`, `received_at`),
    KEY `idx_sms_message_number_time` (`number_id`, `received_at`),
    CONSTRAINT `fk_sms_message_order`
        FOREIGN KEY (`order_id`) REFERENCES `sms_order` (`id`) ON DELETE CASCADE,
    CONSTRAINT `fk_sms_message_number`
        FOREIGN KEY (`number_id`) REFERENCES `sms_number` (`id`) ON DELETE CASCADE,
    CONSTRAINT `fk_sms_message_provider`
        FOREIGN KEY (`provider_id`) REFERENCES `provider` (`id`) ON DELETE RESTRICT
) ENGINE=InnoDB COMMENT='接收到的短信';

CREATE TABLE `provider_call_log` (
    `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    `provider_id` BIGINT UNSIGNED NOT NULL,
    `order_id` BIGINT UNSIGNED NULL,
    `provider_attempt_id` BIGINT UNSIGNED NULL,
    `request_id` VARCHAR(128) NOT NULL,
    `api_action` VARCHAR(64) NOT NULL COMMENT 'ALLOCATE/QUERY_MESSAGE/CANCEL/QUERY_BALANCE/HEALTH',
    `endpoint` VARCHAR(512) NULL,
    `http_method` VARCHAR(16) NULL,
    `http_status` INT NULL,
    `provider_result_code` VARCHAR(128) NULL,
    `success` BIT NOT NULL DEFAULT b'0',
    `duration_ms` BIGINT UNSIGNED NULL,
    `request_summary_json` JSON NULL COMMENT '脱敏请求摘要',
    `response_summary_json` JSON NULL COMMENT '脱敏响应摘要',
    `error_message` VARCHAR(1024) NULL,
    `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_provider_call_request` (`provider_id`, `request_id`),
    KEY `idx_provider_call_provider_time` (`provider_id`, `created_at`),
    KEY `idx_provider_call_order_time` (`order_id`, `created_at`),
    KEY `idx_provider_call_success_time` (`success`, `created_at`),
    CONSTRAINT `fk_provider_call_provider`
        FOREIGN KEY (`provider_id`) REFERENCES `provider` (`id`) ON DELETE RESTRICT,
    CONSTRAINT `fk_provider_call_order`
        FOREIGN KEY (`order_id`) REFERENCES `sms_order` (`id`) ON DELETE SET NULL,
    CONSTRAINT `fk_provider_call_attempt`
        FOREIGN KEY (`provider_attempt_id`) REFERENCES `sms_order_provider_attempt` (`id`) ON DELETE SET NULL
) ENGINE=InnoDB COMMENT='供应商接口调用审计';

-- ============================================================================
