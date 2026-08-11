CREATE TABLE identity_product_config (
    id BIGINT UNSIGNED NOT NULL PRIMARY KEY,
    price DECIMAL(19,4) NOT NULL,
    currency CHAR(3) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    CONSTRAINT chk_identity_config_singleton CHECK (id = 1)
) ENGINE=InnoDB;

INSERT INTO identity_product_config(id, price, currency, version) VALUES (1, 1.0000, 'CNY', 0);

CREATE TABLE identity_inventory (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
    name_ciphertext TEXT NOT NULL,
    name_key_version VARCHAR(64) NOT NULL,
    identity_number_ciphertext TEXT NOT NULL,
    identity_number_hash CHAR(64) NOT NULL,
    identity_number_key_version VARCHAR(64) NOT NULL,
    used TINYINT(1) NOT NULL DEFAULT 0,
    used_by_user_id BIGINT UNSIGNED NULL,
    used_at DATETIME(3) NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_identity_inventory_hash(identity_number_hash),
    KEY idx_identity_inventory_used_id(used, id),
    CONSTRAINT fk_identity_inventory_used_by FOREIGN KEY (used_by_user_id) REFERENCES sys_user(id) ON DELETE SET NULL
) ENGINE=InnoDB;

CREATE TABLE identity_purchase (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
    inventory_id BIGINT UNSIGNED NOT NULL,
    user_id BIGINT UNSIGNED NOT NULL,
    price DECIMAL(19,4) NOT NULL,
    currency CHAR(3) NOT NULL,
    idempotency_key VARCHAR(128) NOT NULL,
    freeze_transaction_no VARCHAR(64) NOT NULL,
    debit_transaction_no VARCHAR(64) NOT NULL,
    purchased_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_identity_purchase_user_key(user_id, idempotency_key),
    UNIQUE KEY uk_identity_purchase_inventory(inventory_id),
    KEY idx_identity_purchase_user_time(user_id, purchased_at),
    CONSTRAINT fk_identity_purchase_inventory FOREIGN KEY (inventory_id) REFERENCES identity_inventory(id),
    CONSTRAINT fk_identity_purchase_user FOREIGN KEY (user_id) REFERENCES sys_user(id)
) ENGINE=InnoDB;
