package com.baba.repository;

import java.math.BigDecimal;

public interface InvoicePaymentSummaryProjection {
    Long getInvoiceId();
    BigDecimal getPaid();
}
