-- TiDB Cloud manual migration for ResolveIT (database: infosys)
-- Purpose:
--   1. Add soft-delete / deactivation columns to users table so deleted accounts
--      cannot log in or reuse existing JWTs while preserving complaint history.
--   2. Create admin_audit_logs table to record administrative account-management
--      actions without storing sensitive data (no passwords, hashes, or tokens).
-- Note: Hibernate ddl-auto is set to "none" and spring.jpa.generate-ddl is "false".
--       Execute this script once using a privileged database admin account BEFORE
--       deploying the updated backend.

ALTER TABLE `infosys`.`users`
    ADD COLUMN `active` TINYINT(1) NOT NULL DEFAULT 1,
    ADD COLUMN `deleted_at` DATETIME(6) NULL;

CREATE TABLE IF NOT EXISTS `infosys`.`admin_audit_logs` (
    `id` BIGINT NOT NULL AUTO_INCREMENT,
    `actor_username` VARCHAR(255) NOT NULL,
    `action` VARCHAR(64) NOT NULL,
    `target_user_id` BIGINT NULL,
    `target_username` VARCHAR(255) NOT NULL,
    `target_role` VARCHAR(32) NOT NULL,
    `details` VARCHAR(500) NULL,
    `created_at` DATETIME(6) NOT NULL,
    PRIMARY KEY (`id`),
    KEY `idx_admin_audit_created_at` (`created_at`),
    KEY `idx_admin_audit_target_user_id` (`target_user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Minimal runtime grants verification reference (do NOT run unless setting up a new user):
-- GRANT SELECT, INSERT ON `infosys`.`admin_audit_logs` TO '<app_user>'@'%';
