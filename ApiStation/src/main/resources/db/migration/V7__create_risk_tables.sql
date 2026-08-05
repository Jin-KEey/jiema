-- ApiStation Flyway migration 7
-- Generated from ApiStation.sql; do not edit after execution in a shared environment.

-- 7. 风控规则和风险事件
-- ============================================================================

CREATE TABLE `risk_rule` (
    `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    `rule_code` VARCHAR(64) NOT NULL,
    `rule_name` VARCHAR(128) NOT NULL,
    `rule_type` VARCHAR(64) NOT NULL COMMENT 'RATE_LIMIT/BLACKLIST/ORDER_FREQUENCY/AMOUNT/COUNTRY/SERVICE',
    `scope` VARCHAR(64) NOT NULL DEFAULT 'GLOBAL' COMMENT 'GLOBAL/USER/IP/API_CLIENT/PRODUCT',
    `priority` INT NOT NULL DEFAULT 100,
    `action` VARCHAR(32) NOT NULL DEFAULT 'REJECT' COMMENT 'ALLOW/REVIEW/REJECT/LIMIT',
    `condition_json` JSON NOT NULL COMMENT '规则条件',
    `status` VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 0,
    `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    `updated_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_risk_rule_code` (`rule_code`),
    KEY `idx_risk_rule_type_status_priority` (`rule_type`, `status`, `priority`)
) ENGINE=InnoDB COMMENT='风控规则';

CREATE TABLE `risk_event` (
    `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    `event_no` VARCHAR(64) NOT NULL,
    `rule_id` BIGINT UNSIGNED NULL,
    `user_id` BIGINT UNSIGNED NULL,
    `order_id` BIGINT UNSIGNED NULL,
    `api_client_id` BIGINT UNSIGNED NULL,
    `event_type` VARCHAR(64) NOT NULL,
    `risk_level` VARCHAR(32) NOT NULL DEFAULT 'MEDIUM' COMMENT 'LOW/MEDIUM/HIGH/CRITICAL',
    `action` VARCHAR(32) NOT NULL COMMENT 'ALLOW/REVIEW/REJECT/LIMIT',
    `subject_type` VARCHAR(32) NULL,
    `subject_value` VARCHAR(255) NULL COMMENT '敏感主体必须脱敏或哈希',
    `detail_json` JSON NULL,
    `client_ip` VARCHAR(64) NULL,
    `status` VARCHAR(32) NOT NULL DEFAULT 'OPEN' COMMENT 'OPEN/HANDLED/IGNORED',
    `handled_by` BIGINT UNSIGNED NULL,
    `handled_at` DATETIME(3) NULL,
    `handle_remark` VARCHAR(512) NULL,
    `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    `updated_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_risk_event_no` (`event_no`),
    KEY `idx_risk_event_user_time` (`user_id`, `created_at`),
    KEY `idx_risk_event_order` (`order_id`),
    KEY `idx_risk_event_level_status` (`risk_level`, `status`, `created_at`),
    KEY `idx_risk_event_ip_time` (`client_ip`, `created_at`),
    CONSTRAINT `fk_risk_event_rule`
        FOREIGN KEY (`rule_id`) REFERENCES `risk_rule` (`id`) ON DELETE SET NULL,
    CONSTRAINT `fk_risk_event_user`
        FOREIGN KEY (`user_id`) REFERENCES `sys_user` (`id`) ON DELETE SET NULL,
    CONSTRAINT `fk_risk_event_order`
        FOREIGN KEY (`order_id`) REFERENCES `sms_order` (`id`) ON DELETE SET NULL,
    CONSTRAINT `fk_risk_event_client`
        FOREIGN KEY (`api_client_id`) REFERENCES `api_client` (`id`) ON DELETE SET NULL,
    CONSTRAINT `fk_risk_event_handler`
        FOREIGN KEY (`handled_by`) REFERENCES `sys_user` (`id`) ON DELETE SET NULL
) ENGINE=InnoDB COMMENT='风险事件';

-- ============================================================================
