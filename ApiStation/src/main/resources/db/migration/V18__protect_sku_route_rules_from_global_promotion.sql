-- SKU-specific route rules must never become global merely because a SKU is removed.
-- The application explicitly disables them on soft delete and removes them on a safe purge.

ALTER TABLE `provider_route_rule`
    DROP FOREIGN KEY `fk_provider_route_sku`,
    ADD CONSTRAINT `fk_provider_route_sku_restrict`
        FOREIGN KEY (`product_sku_id`) REFERENCES `product_sku` (`id`) ON DELETE RESTRICT;
