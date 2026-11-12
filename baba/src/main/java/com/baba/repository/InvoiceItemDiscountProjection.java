package com.baba.repository;

import java.math.BigDecimal;

public interface InvoiceItemDiscountProjection {
    Long getInvoiceId();
    BigDecimal getDiscount();
}
