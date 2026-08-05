-- ApiStation Flyway migration 3
-- Generated from ApiStation.sql; do not edit after execution in a shared environment.

-- 3. 上游供应商、商品映射和路由
-- ============================================================================

CREATE TABLE `provider` (
    `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    `provider_code` VARCHAR(64) NOT NULL COMMENT '供应商编码',
    `provider_name` VARCHAR(128) NOT NULL,
    `provider_type` VARCHAR(32) NOT NULL DEFAULT 'HTTP_API' COMMENT 'MOCK/HTTP_API',
    `base_url` VARCHAR(512) NULL,
    `credential_ciphertext` TEXT NULL COMMENT '应用层加密后的凭据；优先使用外部密钥系统',
    `config_json` JSON NULL COMMENT '不含明文密钥的扩展配置',
    `priority` INT NOT NULL DEFAULT 100 COMMENT '默认优先级，数值越小优先级越高',
    `status` VARCHAR(32) NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE/INACTIVE/MAINTENANCE',
    `health_status` VARCHAR(32) NOT NULL DEFAULT 'UNKNOWN' COMMENT 'UNKNOWN/UP/DOWN/DEGRADED',
    `last_health_check_at` DATETIME(3) NULL,
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 0,
    `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    `updated_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_provider_code` (`provider_code`),
    KEY `idx_provider_status_priority` (`status`, `priority`),
    KEY `idx_provider_health` (`health_status`, `last_health_check_at`)
) ENGINE=InnoDB COMMENT='上游供应商';

CREATE TABLE `provider_product_mapping` (
    `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    `provider_id` BIGINT UNSIGNED NOT NULL,
    `product_sku_id` BIGINT UNSIGNED NOT NULL,
    `external_product_code` VARCHAR(128) NOT NULL COMMENT '上游商品编码',
    `provider_cost` DECIMAL(19,4) NOT NULL DEFAULT 0 COMMENT '最近已知上游成本',
    `currency` CHAR(3) NOT NULL DEFAULT 'CNY',
    `route_priority` INT NOT NULL DEFAULT 100,
    `last_stock` INT NULL COMMENT '最近已知库存，-1 表示未知',
    `last_sync_at` DATETIME(3) NULL,
    `status` VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 0,
    `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    `updated_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_provider_product_mapping` (`provider_id`, `product_sku_id`, `external_product_code`),
    KEY `idx_provider_mapping_sku_route` (`product_sku_id`, `status`, `route_priority`),
    CONSTRAINT `fk_provider_mapping_provider`
        FOREIGN KEY (`provider_id`) REFERENCES `provider` (`id`) ON DELETE RESTRICT,
    CONSTRAINT `fk_provider_mapping_sku`
        FOREIGN KEY (`product_sku_id`) REFERENCES `product_sku` (`id`) ON DELETE RESTRICT,
    CONSTRAINT `ck_provider_mapping_cost` CHECK (`provider_cost` >= 0)
) ENGINE=InnoDB COMMENT='本地商品与供应商商品映射';

CREATE TABLE `provider_route_rule` (
    `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    `rule_code` VARCHAR(64) NOT NULL,
    `rule_name` VARCHAR(128) NOT NULL,
    `product_sku_id` BIGINT UNSIGNED NULL COMMENT '为空时表示全局规则',
    `strategy` VARCHAR(32) NOT NULL DEFAULT 'PRIORITY' COMMENT 'PRIORITY/LOWEST_COST/SUCCESS_RATE/WEIGHTED',
    `rule_json` JSON NULL COMMENT '权重、阈值和切换次数等配置',
    `status` VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 0,
    `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    `updated_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_provider_route_rule_code` (`rule_code`),
    KEY `idx_provider_route_sku_status` (`product_sku_id`, `status`),
    CONSTRAINT `fk_provider_route_sku`
        FOREIGN KEY (`product_sku_id`) REFERENCES `product_sku` (`id`) ON DELETE SET NULL
) ENGINE=InnoDB COMMENT='供应商路由规则';

-- ============================================================================
