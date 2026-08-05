-- ============================================================================
-- ApiStation MySQL 8 初始化脚本
-- 版本：1.2
-- 日期：2026-08-02
-- 字符集：utf8mb4
-- 时间约定：数据库统一保存 UTC，应用展示时转换为用户时区
--
-- 使用说明：
-- 1. 本脚本面向全新数据库，可重复执行 CREATE TABLE IF NOT EXISTS 和种子数据。
-- 2. 如果数据库由运维提前创建，可跳过 CREATE DATABASE 和 USE 两条语句。
-- 3. 密码、API Secret、供应商凭据、手机号和短信正文不得明文写入数据库。
-- 4. 正式接入 Flyway 后，应按业务阶段拆分为不可变更的版本化迁移文件。
-- ============================================================================

SET NAMES utf8mb4;
SET time_zone = '+00:00';

CREATE DATABASE IF NOT EXISTS `api_station`
    DEFAULT CHARACTER SET utf8mb4
    DEFAULT COLLATE utf8mb4_0900_ai_ci;

USE `api_station`;

-- ============================================================================
-- 1. 用户、角色、权限和审计
-- ============================================================================

CREATE TABLE IF NOT EXISTS `sys_user` (
    `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '用户主键',
    `username` VARCHAR(64) NOT NULL COMMENT '登录用户名',
    `email` VARCHAR(191) NULL COMMENT '邮箱',
    `phone_hash` CHAR(64) NULL COMMENT '规范化手机号哈希，用于检索和唯一性判断',
    `phone_masked` VARCHAR(32) NULL COMMENT '脱敏手机号',
    `password_hash` VARCHAR(255) NOT NULL COMMENT '不可逆密码哈希',
    `nickname` VARCHAR(64) NULL COMMENT '昵称',
    `user_type` VARCHAR(32) NOT NULL DEFAULT 'NORMAL' COMMENT '用户类型：NORMAL/ADMIN/SYSTEM',
    `status` VARCHAR(32) NOT NULL DEFAULT 'ACTIVE' COMMENT '状态：PENDING/ACTIVE/DISABLED/LOCKED',
    `real_name_status` VARCHAR(32) NOT NULL DEFAULT 'UNVERIFIED' COMMENT '认证状态',
    `login_failed_count` INT UNSIGNED NOT NULL DEFAULT 0 COMMENT '连续登录失败次数',
    `locked_until` DATETIME(3) NULL COMMENT '锁定截止时间',
    `last_login_at` DATETIME(3) NULL COMMENT '最后登录时间',
    `last_login_ip` VARCHAR(64) NULL COMMENT '最后登录 IP',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '乐观锁版本',
    `deleted` BIT NOT NULL DEFAULT b'0' COMMENT '逻辑删除标记',
    `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    `updated_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_sys_user_username` (`username`),
    UNIQUE KEY `uk_sys_user_email` (`email`),
    UNIQUE KEY `uk_sys_user_phone_hash` (`phone_hash`),
    KEY `idx_sys_user_status_created` (`status`, `created_at`),
    KEY `idx_sys_user_last_login` (`last_login_at`)
) ENGINE=InnoDB COMMENT='系统用户';

CREATE TABLE IF NOT EXISTS `sys_role` (
    `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '角色主键',
    `role_code` VARCHAR(64) NOT NULL COMMENT '角色编码',
    `role_name` VARCHAR(64) NOT NULL COMMENT '角色名称',
    `description` VARCHAR(255) NULL COMMENT '角色描述',
    `status` VARCHAR(32) NOT NULL DEFAULT 'ACTIVE' COMMENT '状态',
    `is_system` BIT NOT NULL DEFAULT b'0' COMMENT '是否系统内置',
    `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    `updated_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_sys_role_code` (`role_code`),
    KEY `idx_sys_role_status` (`status`)
) ENGINE=InnoDB COMMENT='系统角色';

CREATE TABLE IF NOT EXISTS `sys_permission` (
    `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '权限主键',
    `permission_code` VARCHAR(128) NOT NULL COMMENT '权限编码',
    `permission_name` VARCHAR(128) NOT NULL COMMENT '权限名称',
    `permission_type` VARCHAR(32) NOT NULL DEFAULT 'API' COMMENT '权限类型：MENU/API/ACTION',
    `parent_id` BIGINT UNSIGNED NULL COMMENT '父权限',
    `path_pattern` VARCHAR(255) NULL COMMENT '接口或菜单路径',
    `http_method` VARCHAR(16) NULL COMMENT 'HTTP 方法',
    `sort_no` INT NOT NULL DEFAULT 0 COMMENT '排序号',
    `status` VARCHAR(32) NOT NULL DEFAULT 'ACTIVE' COMMENT '状态',
    `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    `updated_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_sys_permission_code` (`permission_code`),
    KEY `idx_sys_permission_parent` (`parent_id`),
    CONSTRAINT `fk_sys_permission_parent`
        FOREIGN KEY (`parent_id`) REFERENCES `sys_permission` (`id`) ON DELETE SET NULL
) ENGINE=InnoDB COMMENT='系统权限';

CREATE TABLE IF NOT EXISTS `sys_user_role` (
    `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    `user_id` BIGINT UNSIGNED NOT NULL,
    `role_id` BIGINT UNSIGNED NOT NULL,
    `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_sys_user_role` (`user_id`, `role_id`),
    KEY `idx_sys_user_role_role` (`role_id`),
    CONSTRAINT `fk_sys_user_role_user`
        FOREIGN KEY (`user_id`) REFERENCES `sys_user` (`id`) ON DELETE CASCADE,
    CONSTRAINT `fk_sys_user_role_role`
        FOREIGN KEY (`role_id`) REFERENCES `sys_role` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB COMMENT='用户角色关联';

CREATE TABLE IF NOT EXISTS `sys_role_permission` (
    `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    `role_id` BIGINT UNSIGNED NOT NULL,
    `permission_id` BIGINT UNSIGNED NOT NULL,
    `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_sys_role_permission` (`role_id`, `permission_id`),
    KEY `idx_sys_role_permission_permission` (`permission_id`),
    CONSTRAINT `fk_sys_role_permission_role`
        FOREIGN KEY (`role_id`) REFERENCES `sys_role` (`id`) ON DELETE CASCADE,
    CONSTRAINT `fk_sys_role_permission_permission`
        FOREIGN KEY (`permission_id`) REFERENCES `sys_permission` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB COMMENT='角色权限关联';

CREATE TABLE IF NOT EXISTS `sys_login_log` (
    `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    `user_id` BIGINT UNSIGNED NULL COMMENT '用户主键，登录失败时可能为空',
    `username` VARCHAR(64) NULL COMMENT '本次尝试的用户名',
    `result` VARCHAR(32) NOT NULL COMMENT 'SUCCESS/FAILED/LOCKED/DISABLED',
    `failure_reason` VARCHAR(255) NULL COMMENT '失败原因，不记录敏感输入',
    `client_ip` VARCHAR(64) NULL,
    `user_agent` VARCHAR(512) NULL,
    `trace_id` VARCHAR(64) NULL,
    `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`id`),
    KEY `idx_sys_login_log_user_time` (`user_id`, `created_at`),
    KEY `idx_sys_login_log_ip_time` (`client_ip`, `created_at`),
    CONSTRAINT `fk_sys_login_log_user`
        FOREIGN KEY (`user_id`) REFERENCES `sys_user` (`id`) ON DELETE SET NULL
) ENGINE=InnoDB COMMENT='用户登录日志';

CREATE TABLE IF NOT EXISTS `sys_operation_log` (
    `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    `operator_id` BIGINT UNSIGNED NULL COMMENT '操作人',
    `operator_type` VARCHAR(32) NOT NULL DEFAULT 'USER' COMMENT 'USER/ADMIN/SYSTEM/API',
    `module` VARCHAR(64) NOT NULL COMMENT '业务模块',
    `operation` VARCHAR(128) NOT NULL COMMENT '操作名称',
    `target_type` VARCHAR(64) NULL COMMENT '目标类型',
    `target_id` VARCHAR(128) NULL COMMENT '目标业务标识',
    `result` VARCHAR(32) NOT NULL COMMENT 'SUCCESS/FAILED',
    `detail_json` JSON NULL COMMENT '脱敏后的操作摘要',
    `client_ip` VARCHAR(64) NULL,
    `trace_id` VARCHAR(64) NULL,
    `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`id`),
    KEY `idx_sys_operation_operator_time` (`operator_id`, `created_at`),
    KEY `idx_sys_operation_target` (`target_type`, `target_id`),
    KEY `idx_sys_operation_module_time` (`module`, `created_at`),
    CONSTRAINT `fk_sys_operation_user`
        FOREIGN KEY (`operator_id`) REFERENCES `sys_user` (`id`) ON DELETE SET NULL
) ENGINE=InnoDB COMMENT='关键操作审计日志';

-- ============================================================================
-- 2. 国家、服务项目和商品
-- ============================================================================

CREATE TABLE IF NOT EXISTS `product_country` (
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

CREATE TABLE IF NOT EXISTS `product_service` (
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

CREATE TABLE IF NOT EXISTS `product_sku` (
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
-- 3. 上游供应商、商品映射和路由
-- ============================================================================

CREATE TABLE IF NOT EXISTS `provider` (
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

CREATE TABLE IF NOT EXISTS `provider_product_mapping` (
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

CREATE TABLE IF NOT EXISTS `provider_route_rule` (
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
-- 4. 钱包、充值和资金流水
-- ============================================================================

CREATE TABLE IF NOT EXISTS `wallet_account` (
    `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    `user_id` BIGINT UNSIGNED NOT NULL,
    `currency` CHAR(3) NOT NULL DEFAULT 'CNY',
    `available_balance` DECIMAL(19,4) NOT NULL DEFAULT 0 COMMENT '可用余额',
    `frozen_balance` DECIMAL(19,4) NOT NULL DEFAULT 0 COMMENT '冻结余额',
    `status` VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '余额并发更新乐观锁',
    `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    `updated_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_wallet_account_user_currency` (`user_id`, `currency`),
    KEY `idx_wallet_account_status` (`status`),
    CONSTRAINT `fk_wallet_account_user`
        FOREIGN KEY (`user_id`) REFERENCES `sys_user` (`id`) ON DELETE RESTRICT,
    CONSTRAINT `ck_wallet_available_nonnegative` CHECK (`available_balance` >= 0),
    CONSTRAINT `ck_wallet_frozen_nonnegative` CHECK (`frozen_balance` >= 0)
) ENGINE=InnoDB COMMENT='用户钱包账户';

CREATE TABLE IF NOT EXISTS `wallet_recharge_order` (
    `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    `recharge_no` VARCHAR(64) NOT NULL COMMENT '充值单号',
    `user_id` BIGINT UNSIGNED NOT NULL,
    `account_id` BIGINT UNSIGNED NOT NULL,
    `amount` DECIMAL(19,4) NOT NULL,
    `currency` CHAR(3) NOT NULL DEFAULT 'CNY',
    `channel` VARCHAR(32) NOT NULL DEFAULT 'MANUAL' COMMENT 'MANUAL/TEST/支付渠道编码',
    `external_trade_no` VARCHAR(128) NULL,
    `idempotency_key` VARCHAR(128) NOT NULL,
    `status` VARCHAR(32) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/PAID/CLOSED/FAILED',
    `paid_at` DATETIME(3) NULL,
    `expires_at` DATETIME(3) NULL,
    `remark` VARCHAR(512) NULL,
    `version` BIGINT UNSIGNED NOT NULL DEFAULT 0,
    `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    `updated_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_wallet_recharge_no` (`recharge_no`),
    UNIQUE KEY `uk_wallet_recharge_idempotency` (`user_id`, `idempotency_key`),
    UNIQUE KEY `uk_wallet_recharge_external` (`channel`, `external_trade_no`),
    KEY `idx_wallet_recharge_user_status` (`user_id`, `status`, `created_at`),
    CONSTRAINT `fk_wallet_recharge_user`
        FOREIGN KEY (`user_id`) REFERENCES `sys_user` (`id`) ON DELETE RESTRICT,
    CONSTRAINT `fk_wallet_recharge_account`
        FOREIGN KEY (`account_id`) REFERENCES `wallet_account` (`id`) ON DELETE RESTRICT,
    CONSTRAINT `ck_wallet_recharge_amount` CHECK (`amount` > 0)
) ENGINE=InnoDB COMMENT='钱包充值订单';

CREATE TABLE IF NOT EXISTS `wallet_transaction` (
    `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    `transaction_no` VARCHAR(64) NOT NULL COMMENT '资金流水号',
    `account_id` BIGINT UNSIGNED NOT NULL,
    `user_id` BIGINT UNSIGNED NOT NULL,
    `biz_type` VARCHAR(32) NOT NULL COMMENT 'RECHARGE/FREEZE/DEBIT/UNFREEZE/REFUND/ADJUST',
    `biz_no` VARCHAR(64) NOT NULL COMMENT '关联业务号',
    `direction` VARCHAR(16) NOT NULL COMMENT 'IN/OUT/FREEZE/UNFREEZE',
    `amount` DECIMAL(19,4) NOT NULL COMMENT '本次变动绝对金额',
    `currency` CHAR(3) NOT NULL DEFAULT 'CNY',
    `available_before` DECIMAL(19,4) NOT NULL,
    `available_after` DECIMAL(19,4) NOT NULL,
    `frozen_before` DECIMAL(19,4) NOT NULL,
    `frozen_after` DECIMAL(19,4) NOT NULL,
    `idempotency_key` VARCHAR(128) NOT NULL,
    `reference_transaction_no` VARCHAR(64) NULL COMMENT '退款等反向流水对应的原流水',
    `remark` VARCHAR(512) NULL,
    `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_wallet_transaction_no` (`transaction_no`),
    UNIQUE KEY `uk_wallet_transaction_idempotency` (`user_id`, `idempotency_key`),
    KEY `idx_wallet_transaction_account_time` (`account_id`, `created_at`),
    KEY `idx_wallet_transaction_biz` (`biz_type`, `biz_no`),
    KEY `idx_wallet_transaction_reference` (`reference_transaction_no`),
    CONSTRAINT `fk_wallet_transaction_account`
        FOREIGN KEY (`account_id`) REFERENCES `wallet_account` (`id`) ON DELETE RESTRICT,
    CONSTRAINT `fk_wallet_transaction_user`
        FOREIGN KEY (`user_id`) REFERENCES `sys_user` (`id`) ON DELETE RESTRICT,
    CONSTRAINT `ck_wallet_transaction_amount` CHECK (`amount` > 0),
    CONSTRAINT `ck_wallet_transaction_available` CHECK (`available_before` >= 0 AND `available_after` >= 0),
    CONSTRAINT `ck_wallet_transaction_frozen` CHECK (`frozen_before` >= 0 AND `frozen_after` >= 0)
) ENGINE=InnoDB COMMENT='不可随意修改的资金流水';

-- ============================================================================
-- 5. 短信订单、号码、消息和供应商调用
-- ============================================================================

CREATE TABLE IF NOT EXISTS `sms_order` (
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

CREATE TABLE IF NOT EXISTS `sms_order_status_log` (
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

CREATE TABLE IF NOT EXISTS `sms_order_provider_attempt` (
    `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    `attempt_no` VARCHAR(64) NOT NULL,
    `order_id` BIGINT UNSIGNED NOT NULL,
    `provider_id` BIGINT UNSIGNED NOT NULL,
    `provider_mapping_id` BIGINT UNSIGNED NULL,
    `sequence_no` INT UNSIGNED NOT NULL COMMENT '本订单第几次供应商尝试',
    `external_order_id` VARCHAR(128) NULL,
    `request_id` VARCHAR(128) NULL,
    `provider_cost` DECIMAL(19,4) NULL,
    `external_product_code_snapshot` VARCHAR(128) NULL COMMENT '下单时锁定的上游商品编码',
    `provider_cost_snapshot` DECIMAL(19,4) NULL COMMENT '下单时锁定的上游成本',
    `currency_snapshot` CHAR(3) NULL COMMENT '下单时锁定的成本币种',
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
    CONSTRAINT `ck_sms_provider_attempt_cost` CHECK (`provider_cost` IS NULL OR `provider_cost` >= 0),
    CONSTRAINT `ck_sms_provider_attempt_cost_snapshot`
        CHECK (`provider_cost_snapshot` IS NULL OR `provider_cost_snapshot` >= 0)
) ENGINE=InnoDB COMMENT='订单供应商分配尝试记录';

CREATE TABLE IF NOT EXISTS `sms_number` (
    `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    `order_id` BIGINT UNSIGNED NOT NULL,
    `provider_id` BIGINT UNSIGNED NOT NULL,
    `provider_attempt_id` BIGINT UNSIGNED NULL,
    `country_code` VARCHAR(8) NOT NULL,
    `phone_number_ciphertext` TEXT NOT NULL COMMENT '应用层加密后的完整号码',
    `phone_number_key_version` VARCHAR(64) NOT NULL DEFAULT 'v1' COMMENT '号码密文使用的消息保护密钥版本',
    `phone_number_masked` VARCHAR(64) NOT NULL COMMENT '脱敏号码',
    `phone_number_hash` CHAR(64) NOT NULL COMMENT '规范化号码哈希',
    `external_number_id` VARCHAR(128) NULL,
    `status` VARCHAR(32) NOT NULL DEFAULT 'ALLOCATED' COMMENT 'ALLOCATED/ACTIVE/RELEASE_REQUESTING/RELEASE_OUTCOME_UNKNOWN/RELEASE_FAILED/RELEASED/BLACKLISTED/EXPIRED',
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

CREATE TABLE IF NOT EXISTS `sms_message` (
    `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    `order_id` BIGINT UNSIGNED NOT NULL,
    `number_id` BIGINT UNSIGNED NOT NULL,
    `provider_id` BIGINT UNSIGNED NOT NULL,
    `external_message_id` VARCHAR(128) NULL,
    `dedup_key` CHAR(64) NOT NULL COMMENT '应用生成的消息去重键',
    `content_ciphertext` TEXT NOT NULL COMMENT '应用层加密后的短信正文',
    `content_key_version` VARCHAR(64) NOT NULL DEFAULT 'v1' COMMENT '短信正文密文使用的消息保护密钥版本',
    `content_masked` VARCHAR(512) NULL COMMENT '用于审计展示的脱敏摘要',
    `content_hash` CHAR(64) NOT NULL COMMENT '正文哈希',
    `verification_code_ciphertext` TEXT NULL COMMENT '应用层加密后的验证码',
    `verification_code_key_version` VARCHAR(64) NULL COMMENT '验证码密文使用的消息保护密钥版本',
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

CREATE TABLE IF NOT EXISTS `provider_call_log` (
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
-- 6. 开放 API、请求审计和幂等
-- ============================================================================

CREATE TABLE IF NOT EXISTS `api_client` (
    `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    `client_id` VARCHAR(64) NOT NULL COMMENT '公开客户端 ID',
    `user_id` BIGINT UNSIGNED NOT NULL COMMENT '所属用户',
    `client_name` VARCHAR(128) NOT NULL,
    `secret_hash` VARCHAR(255) NOT NULL COMMENT 'Secret 哈希，不保存明文 Secret',
    `secret_ciphertext` VARCHAR(1024) NULL COMMENT 'API Secret 的 AES-256-GCM 密文，不保存明文',
    `secret_key_version` VARCHAR(64) NULL COMMENT '保护密文所用主密钥版本',
    `secret_rotated_at` DATETIME(3) NULL COMMENT 'Secret 最近生成或重置时间',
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

CREATE TABLE IF NOT EXISTS `api_request_log` (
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

CREATE TABLE IF NOT EXISTS `biz_idempotency_record` (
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
-- 7. 风控规则和风险事件
-- ============================================================================

CREATE TABLE IF NOT EXISTS `risk_rule` (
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

CREATE TABLE IF NOT EXISTS `risk_event` (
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
-- 8. 初始角色和权限种子数据
-- 不创建默认管理员用户，避免内置弱密码。
-- ============================================================================

INSERT IGNORE INTO `sys_role` (`role_code`, `role_name`, `description`, `status`, `is_system`)
VALUES
    ('ADMIN', '系统管理员', '拥有后台管理权限', 'ACTIVE', 1),
    ('USER', '普通用户', '使用网站和用户 API 的基础角色', 'ACTIVE', 1);

INSERT IGNORE INTO `sys_permission`
    (`permission_code`, `permission_name`, `permission_type`, `sort_no`, `status`)
VALUES
    ('system:admin', '系统管理', 'ACTION', 10, 'ACTIVE'),
    ('user:read', '查看用户', 'API', 20, 'ACTIVE'),
    ('user:write', '管理用户', 'API', 21, 'ACTIVE'),
    ('product:read', '查看商品', 'API', 30, 'ACTIVE'),
    ('product:write', '管理商品', 'API', 31, 'ACTIVE'),
    ('order:read', '查看订单', 'API', 40, 'ACTIVE'),
    ('order:write', '操作订单', 'API', 41, 'ACTIVE'),
    ('wallet:read', '查看钱包', 'API', 50, 'ACTIVE'),
    ('wallet:write', '操作钱包', 'API', 51, 'ACTIVE'),
    ('provider:read', '查看供应商', 'API', 60, 'ACTIVE'),
    ('provider:write', '管理供应商', 'API', 61, 'ACTIVE'),
    ('api-client:manage', '管理 API 客户端', 'API', 70, 'ACTIVE'),
    ('risk:read', '查看风控', 'API', 80, 'ACTIVE'),
    ('risk:write', '管理风控', 'API', 81, 'ACTIVE'),
    ('audit:read', '查看审计日志', 'API', 90, 'ACTIVE');

INSERT IGNORE INTO `sys_role_permission` (`role_id`, `permission_id`)
SELECT `r`.`id`, `p`.`id`
FROM `sys_role` `r`
CROSS JOIN `sys_permission` `p`
WHERE `r`.`role_code` = 'ADMIN';

INSERT IGNORE INTO `sys_role_permission` (`role_id`, `permission_id`)
SELECT `r`.`id`, `p`.`id`
FROM `sys_role` `r`
JOIN `sys_permission` `p`
    ON `p`.`permission_code` IN (
        'product:read',
        'order:read',
        'order:write',
        'wallet:read',
        'api-client:manage'
    )
WHERE `r`.`role_code` = 'USER';

-- ============================================================================
-- 初始化结束
-- ============================================================================
