-- Adds an explicit product protocol and the immutable order input required by
-- LUBAN's general/keyword SMS receiving API.

ALTER TABLE `product_sku`
    ADD COLUMN `product_type` VARCHAR(32) NOT NULL DEFAULT 'VERIFICATION_CODE'
        COMMENT 'VERIFICATION_CODE/GENERAL_SMS' AFTER `service_id`,
    ADD KEY `idx_product_sku_type_status` (`product_type`, `status`, `sort_no`);

ALTER TABLE `sms_order`
    ADD COLUMN `product_type_snapshot` VARCHAR(32) NOT NULL DEFAULT 'VERIFICATION_CODE'
        COMMENT 'Immutable product protocol snapshot' AFTER `sku_name_snapshot`,
    ADD COLUMN `reception_keyword` VARCHAR(128) NULL
        COMMENT 'Keyword used by general SMS products' AFTER `product_type_snapshot`,
    ADD KEY `idx_sms_order_type_status` (`product_type_snapshot`, `status`);
