-- ApiStation Flyway migration 4
-- Generated from ApiStation.sql; do not edit after execution in a shared environment.

-- 4. 钱包、充值和资金流水
-- ============================================================================

CREATE TABLE `wallet_account` (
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

CREATE TABLE `wallet_recharge_order` (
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

CREATE TABLE `wallet_transaction` (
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
