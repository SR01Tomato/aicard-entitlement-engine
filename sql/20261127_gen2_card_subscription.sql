-- AICard Gen2 Embedded Pro Monthly Subscription Table (12,000 credits / 30 days)
CREATE TABLE IF NOT EXISTS `user_gen2_card_subscription` (
    `id`                   BIGINT       NOT NULL AUTO_INCREMENT COMMENT 'Primary Key',
    `user_id`              BIGINT       NOT NULL COMMENT 'HostApp Pro User ID',
    `status`               TINYINT      NOT NULL DEFAULT 0 COMMENT '0-Inactive/Expired, 1-Active',
    `started_at`           DATETIME     NULL COMMENT 'Current cycle start timestamp',
    `expire_at`            DATETIME     NULL COMMENT 'Current cycle expiration timestamp',
    `last_order_no`        VARCHAR(64)  NULL COMMENT 'Latest compute-credit ledger operation number',
    `last_idempotency_key` VARCHAR(64)  NULL COMMENT 'Latest idempotency key preventing double-charge',
    `create_time`          DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time`          DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_user_id` (`user_id`),
    UNIQUE KEY `uk_last_idempotency_key` (`last_idempotency_key`),
    KEY `idx_expire_at` (`status`, `expire_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AICard Gen2 embedded Pro compute-credit subscription';

-- Rollback:
-- DROP TABLE IF EXISTS `user_gen2_card_subscription`;
