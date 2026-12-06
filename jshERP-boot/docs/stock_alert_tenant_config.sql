-- Additive migration. Run against the explicitly selected test database first.
-- Existing companies without a row continue to use six months.
CREATE TABLE IF NOT EXISTS jsh_stock_alert_config (
  tenant_id BIGINT NOT NULL PRIMARY KEY,
  months INT NOT NULL DEFAULT 6,
  version BIGINT NOT NULL DEFAULT 0,
  updated_by BIGINT NULL,
  updated_at DATETIME NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- MySQL 5.7-compatible idempotent indexes. Keep row locks scoped to one company.
SET @alert_index_sql = IF(EXISTS(SELECT 1 FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='jsh_material' AND INDEX_NAME='idx_alert_tenant_id'), 'SELECT 1', 'ALTER TABLE jsh_material ADD INDEX idx_alert_tenant_id (tenant_id,id)');
PREPARE alert_index_stmt FROM @alert_index_sql;
EXECUTE alert_index_stmt;
DEALLOCATE PREPARE alert_index_stmt;
SET @alert_index_sql = IF(EXISTS(SELECT 1 FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='jsh_material_current_stock' AND INDEX_NAME='idx_alert_tenant_material'), 'SELECT 1', 'ALTER TABLE jsh_material_current_stock ADD INDEX idx_alert_tenant_material (tenant_id,material_id)');
PREPARE alert_index_stmt FROM @alert_index_sql;
EXECUTE alert_index_stmt;
DEALLOCATE PREPARE alert_index_stmt;
CREATE TABLE IF NOT EXISTS jsh_stock_alert_config_history (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  tenant_id BIGINT NOT NULL,
  old_months INT NOT NULL,
  new_months INT NOT NULL,
  updated_by BIGINT NOT NULL,
  created_at DATETIME NOT NULL,
  KEY idx_tenant_created (tenant_id,created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
