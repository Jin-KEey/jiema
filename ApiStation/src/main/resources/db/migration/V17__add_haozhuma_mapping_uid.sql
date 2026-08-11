-- Store the optional Haozhuma docking-code UID alongside the numeric SID.
-- A null UID keeps the documented single-docking-code flow unchanged.

ALTER TABLE `provider_product_mapping`
    ADD COLUMN `external_product_uid` VARCHAR(128) NULL
        COMMENT 'Haozhuma 对接码 UID；其他供应商为空'
        AFTER `external_product_code`;

ALTER TABLE `sms_order_provider_attempt`
    ADD COLUMN `external_product_uid_snapshot` VARCHAR(128) NULL
        COMMENT '下单时锁定的 Haozhuma 对接码 UID'
        AFTER `external_product_code_snapshot`;
