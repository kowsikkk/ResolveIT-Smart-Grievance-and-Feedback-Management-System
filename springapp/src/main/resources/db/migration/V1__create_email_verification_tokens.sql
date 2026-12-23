-- TiDB Cloud manual migration for ResolveIT (database: infosys)
-- Purpose: Create ONLY the new email_verification_tokens table.
-- Safety: Does NOT modify or drop any existing tables or records.
-- Note: Hibernate ddl-auto is set to "none" and spring.jpa.generate-ddl is "false".
--       Execute this script once using a privileged database admin account.
--       The runtime application user only requires SELECT, INSERT, UPDATE, and DELETE.

CREATE TABLE IF NOT EXISTS `infosys`.`email_verification_tokens` (
    `id` BIGINT NOT NULL AUTO_INCREMENT,
    `email` VARCHAR(254) NOT NULL,
    `request_id` VARCHAR(64) NOT NULL,
    `token_hash` VARCHAR(64) NOT NULL,
    `created_at` DATETIME(6) NOT NULL,
    `expires_at` DATETIME(6) NOT NULL,
    `verified` TINYINT(1) NOT NULL DEFAULT 0,
    `verified_at` DATETIME(6) NULL,
    `used` TINYINT(1) NOT NULL DEFAULT 0,
    `used_at` DATETIME(6) NULL,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_email_verification_request_id` (`request_id`),
    UNIQUE KEY `uk_email_verification_token_hash` (`token_hash`),
    KEY `idx_email_verification_email_used` (`email`, `used`),
    KEY `idx_email_verification_expires_at` (`expires_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Minimal runtime grants verification reference (do NOT run unless setting up a new user):
-- GRANT SELECT, INSERT, UPDATE, DELETE ON `infosys`.`email_verification_tokens` TO '<app_user>'@'%';
