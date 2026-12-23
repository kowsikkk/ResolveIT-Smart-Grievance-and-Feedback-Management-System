-- TiDB Cloud manual migration for ResolveIT (database: infosys)
-- Purpose: Create the persistent global daily email send quota table.
-- Safety: Does NOT modify or drop any existing tables or records.
-- Note: Hibernate ddl-auto is set to "none" and spring.jpa.generate-ddl is "false".
--       Execute this script once using a privileged database admin account.
--       The runtime application user only requires SELECT, INSERT, UPDATE, and DELETE.

CREATE TABLE IF NOT EXISTS `infosys`.`email_send_quotas` (
    `quota_date` DATE NOT NULL,
    `sent_count` INT NOT NULL DEFAULT 0,
    `updated_at` DATETIME(6) NOT NULL,
    PRIMARY KEY (`quota_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Minimal runtime grants verification reference (do NOT run unless setting up a new user):
-- GRANT SELECT, INSERT, UPDATE, DELETE ON `infosys`.`email_send_quotas` TO '<app_user>'@'%';
