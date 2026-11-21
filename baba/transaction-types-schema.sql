-- Manual migration only. Take a verified backup before applying to baba_db.
-- Existing EXPENSE and INCOME values remain unchanged and in the same order.
ALTER TABLE transactions MODIFY COLUMN type ENUM(
  'EXPENSE', 'INCOME',
  'CUSTOMER_PAYMENT', 'SUPPLIER_PAYMENT',
  'CUSTOMER_REFUND', 'SUPPLIER_REFUND',
  'CUSTOMER_ADVANCE', 'SUPPLIER_ADVANCE'
) NOT NULL;
