-- Invalidate existing sessions after security-sensitive credential changes.
ALTER TABLE `sys_user`
    ADD COLUMN `auth_version` BIGINT UNSIGNED NOT NULL DEFAULT 0
        COMMENT '认证版本；密码重置后递增并使旧会话失效'
        AFTER `last_login_ip`;
