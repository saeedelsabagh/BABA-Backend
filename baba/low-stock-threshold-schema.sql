-- Apply once to baba_db before starting the backend version with low-stock alerts.
-- Additive only: existing stock rows keep their data and start with alerts disabled.
ALTER TABLE warehouse_stock
  ADD COLUMN low_stock_threshold INT NOT NULL DEFAULT 0;
