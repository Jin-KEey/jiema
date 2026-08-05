-- ApiStation Flyway migration 8
-- Generated from ApiStation.sql; do not edit after execution in a shared environment.

-- 8. 初始角色和权限种子数据
-- 不创建默认管理员用户，避免内置弱密码。
-- ============================================================================

INSERT INTO `sys_role` (`role_code`, `role_name`, `description`, `status`, `is_system`)
VALUES
    ('ADMIN', '系统管理员', '拥有后台管理权限', 'ACTIVE', 1),
    ('USER', '普通用户', '使用网站和用户 API 的基础角色', 'ACTIVE', 1);

INSERT INTO `sys_permission`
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
