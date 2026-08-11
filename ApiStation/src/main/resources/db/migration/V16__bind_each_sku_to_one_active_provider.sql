-- A manually listed SKU is fulfilled by exactly one active supplier mapping.
-- Inactive historical mappings remain available for audit and later reuse.

ALTER TABLE `provider_product_mapping`
    ADD COLUMN `active_product_sku_id` BIGINT UNSIGNED
        GENERATED ALWAYS AS (
            CASE WHEN `status` = 'ACTIVE' THEN `product_sku_id` ELSE NULL END
        ) STORED,
    ADD UNIQUE KEY `uk_provider_mapping_active_sku` (`active_product_sku_id`);
