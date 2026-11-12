package com.baba.exception;

public class InsufficientStockException extends BusinessRuleException {

    private final Long productId;
    private final Long warehouseId;
    private final int requestedQuantity;
    private final int availableQuantity;

    public InsufficientStockException(
            Long productId,
            Long warehouseId,
            int requestedQuantity,
            int availableQuantity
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

    public int getRequestedQuantity() {
        return requestedQuantity;
    }

    public int getAvailableQuantity() {
        return availableQuantity;
    }
}
