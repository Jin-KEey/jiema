-- ApiStation Flyway migration 11
-- Register the fixed Luban adapter without credentials and freeze routing facts per attempt.

ALTER TABLE `sms_order_provider_attempt`
    ADD COLUMN `external_product_code_snapshot` VARCHAR(128) NULL
        COMMENT '下单时锁定的上游商品编码' AFTER `provider_cost`,
    ADD COLUMN `provider_cost_snapshot` DECIMAL(19,4) NULL
        COMMENT '下单时锁定的上游成本' AFTER `external_product_code_snapshot`,
    ADD COLUMN `currency_snapshot` CHAR(3) NULL
        COMMENT '下单时锁定的成本币种' AFTER `provider_cost_snapshot`,
    ADD CONSTRAINT `ck_sms_provider_attempt_cost_snapshot`
        CHECK (`provider_cost_snapshot` IS NULL OR `provider_cost_snapshot` >= 0);

ALTER TABLE `sms_number`
    MODIFY COLUMN `status` VARCHAR(32) NOT NULL DEFAULT 'ALLOCATED'
        COMMENT 'ALLOCATED/ACTIVE/RELEASE_REQUESTING/RELEASE_OUTCOME_UNKNOWN/RELEASE_FAILED/RELEASED/BLACKLISTED/EXPIRED';

INSERT INTO `provider` (
    `provider_code`, `provider_name`, `provider_type`, `base_url`,
    `priority`, `status`, `health_status`)
SELECT
    'LUBAN', 'Luban SMS', 'HTTP_API', 'https://lubansms.com/v2/api/',
    100, 'ACTIVE', 'UNKNOWN'
WHERE NOT EXISTS (
    SELECT 1 FROM `provider` WHERE `provider_code` = 'LUBAN'
);
