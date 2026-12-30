package com.baba.exception;

import java.math.BigDecimal;

public class InsufficientStockException extends BusinessRuleException {

    private final Long productId;
    private final Long warehouseId;
    private final BigDecimal requestedQuantity;
    private final BigDecimal availableQuantity;

    public InsufficientStockException(
            Long productId,
            Long warehouseId,
            BigDecimal requestedQuantity,
            BigDecimal availableQuantity
    ) {
        super("الكمية غير كافية في المخزن رقم " + warehouseId
                + " للصنف رقم " + productId
                + ". الكمية المطلوبة: " + requestedQuantity
                + "، والكمية المتاحة: " + availableQuantity + ".");
        this.productId = productId;
        this.warehouseId = warehouseId;
        this.requestedQuantity = requestedQuantity;
        this.availableQuantity = availableQuantity;
    }

    public Long getProductId() {
        return productId;
    }

    public Long getWarehouseId() {
        return warehouseId;
    }

    public BigDecimal getRequestedQuantity() {
        return requestedQuantity;
    }

    public BigDecimal getAvailableQuantity() {
        return availableQuantity;
    }
}
