-- ApiStation Flyway migration 1
-- Generated from ApiStation.sql; do not edit after execution in a shared environment.

-- 1. 用户、角色、权限和审计
-- ============================================================================

CREATE TABLE `sys_user` (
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

CREATE TABLE `sys_role` (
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

CREATE TABLE `sys_permission` (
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

CREATE TABLE `sys_user_role` (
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

CREATE TABLE `sys_role_permission` (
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

CREATE TABLE `sys_login_log` (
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

CREATE TABLE `sys_operation_log` (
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
