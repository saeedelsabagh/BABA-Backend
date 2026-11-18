-- Apply only after taking and restoring a disposable test backup.
-- Additive tables; existing BABA tables and rows are not changed.
CREATE TABLE backup_devices (
  id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL PRIMARY KEY,
  admin_user_id BIGINT NULL,
  original_admin_user_id BIGINT NOT NULL,
  token_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  auto_download BOOLEAN NOT NULL DEFAULT FALSE,
  created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  last_seen_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  UNIQUE KEY uq_backup_device_token (token_hash),
  KEY ix_backup_device_admin (admin_user_id),
  CONSTRAINT fk_backup_device_admin FOREIGN KEY (admin_user_id) REFERENCES app_users(id) ON DELETE SET NULL
);

CREATE TABLE backup_downloads (
  device_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  backup_name VARCHAR(96) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  claim_token CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  size_bytes BIGINT NOT NULL,
  sha256 CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  claimed_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  download_started_at TIMESTAMP(6) NULL,
  served_at TIMESTAMP(6) NULL,
  completed_at TIMESTAMP(6) NULL,
  PRIMARY KEY (device_id, backup_name),
  CONSTRAINT fk_backup_download_device FOREIGN KEY (device_id) REFERENCES backup_devices(id) ON DELETE RESTRICT
);
