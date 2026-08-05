-- ApiStation Flyway migration 2
-- Generated from ApiStation.sql; do not edit after execution in a shared environment.

-- 2. 国家、服务项目和商品
-- ============================================================================

CREATE TABLE `product_country` (
    `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    `country_code` VARCHAR(8) NOT NULL COMMENT '国家或地区编码',
    `dial_code` VARCHAR(16) NULL COMMENT '国际电话区号',
    `name_cn` VARCHAR(128) NOT NULL COMMENT '中文名称',
    `name_en` VARCHAR(128) NULL COMMENT '英文名称',
    `icon_url` VARCHAR(512) NULL COMMENT '图标地址',
    `sort_no` INT NOT NULL DEFAULT 0,
    `status` VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 0,
    `deleted` BIT NOT NULL DEFAULT b'0',
    `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    `updated_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_product_country_code` (`country_code`),
    KEY `idx_product_country_status_sort` (`status`, `sort_no`)
) ENGINE=InnoDB COMMENT='商品国家或地区';

CREATE TABLE `product_service` (
    `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    `service_code` VARCHAR(64) NOT NULL COMMENT '本地服务编码',
    `service_name` VARCHAR(128) NOT NULL COMMENT '服务名称',
    `platform_name` VARCHAR(128) NULL COMMENT '目标平台显示名称',
    `description` VARCHAR(512) NULL,
    `icon_url` VARCHAR(512) NULL,
    `sort_no` INT NOT NULL DEFAULT 0,
    `status` VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 0,
    `deleted` BIT NOT NULL DEFAULT b'0',
    `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    `updated_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_product_service_code` (`service_code`),
    KEY `idx_product_service_status_sort` (`status`, `sort_no`)
) ENGINE=InnoDB COMMENT='短信服务项目';

CREATE TABLE `product_sku` (
    `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    `sku_code` VARCHAR(96) NOT NULL COMMENT '本地 SKU 编码',
    `country_id` BIGINT UNSIGNED NOT NULL,
    `service_id` BIGINT UNSIGNED NOT NULL,
    `operator_code` VARCHAR(64) NOT NULL DEFAULT 'ANY' COMMENT '运营商编码',
    `sale_price` DECIMAL(19,4) NOT NULL COMMENT '销售价格',
    `currency` CHAR(3) NOT NULL DEFAULT 'CNY' COMMENT 'ISO 4217 币种',
    `validity_seconds` INT UNSIGNED NOT NULL DEFAULT 1200 COMMENT '号码有效秒数',
    `daily_limit_per_user` INT UNSIGNED NULL COMMENT '单用户每日限购，空表示不限',
    `sort_no` INT NOT NULL DEFAULT 0,
    `status` VARCHAR(32) NOT NULL DEFAULT 'ACTIVE' COMMENT 'DRAFT/ACTIVE/INACTIVE',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 0,
    `deleted` BIT NOT NULL DEFAULT b'0',
    `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    `updated_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_product_sku_code` (`sku_code`),
    UNIQUE KEY `uk_product_sku_dimension` (`country_id`, `service_id`, `operator_code`, `currency`),
    KEY `idx_product_sku_status_sort` (`status`, `sort_no`),
    KEY `idx_product_sku_service` (`service_id`, `status`),
    CONSTRAINT `fk_product_sku_country`
        FOREIGN KEY (`country_id`) REFERENCES `product_country` (`id`) ON DELETE RESTRICT,
    CONSTRAINT `fk_product_sku_service`
        FOREIGN KEY (`service_id`) REFERENCES `product_service` (`id`) ON DELETE RESTRICT,
    CONSTRAINT `ck_product_sku_price` CHECK (`sale_price` >= 0),
    CONSTRAINT `ck_product_sku_validity` CHECK (`validity_seconds` > 0)
) ENGINE=InnoDB COMMENT='可销售商品 SKU';

-- ============================================================================
