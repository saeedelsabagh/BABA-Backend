package com.baba.exception;

import java.math.BigDecimal;

public class InsufficientStockException extends BusinessRuleException {

    private final Long productId;
    private final Long warehouseId;
    private final String productName;
    private final String warehouseName;
    private final BigDecimal requestedQuantity;
    private final BigDecimal availableQuantity;

    public InsufficientStockException(
            Long productId,
            Long warehouseId,
            BigDecimal requestedQuantity,
            BigDecimal availableQuantity
    ) {
        this(productId, warehouseId, null, null, requestedQuantity, availableQuantity);
    }

    public InsufficientStockException(
            Long productId,
            Long warehouseId,
            String productName,
            String warehouseName,
            BigDecimal requestedQuantity,
            BigDecimal availableQuantity
    ) {
        super(message(productId, warehouseId, productName, warehouseName,
                requestedQuantity, availableQuantity));
        this.productId = productId;
        this.warehouseId = warehouseId;
        this.productName = productName;
        this.warehouseName = warehouseName;
        this.requestedQuantity = requestedQuantity;
        this.availableQuantity = availableQuantity;
    }

    private static String message(
            Long productId,
            Long warehouseId,
            String productName,
            String warehouseName,
            BigDecimal requestedQuantity,
            BigDecimal availableQuantity
    ) {
        String product = productName == null || productName.isBlank()
                ? "رقم " + productId
                : "«" + productName.trim() + "»";
        String warehouse = warehouseName == null || warehouseName.isBlank()
                ? "رقم " + warehouseId
                : "«" + warehouseName.trim() + "»";
        return "الكمية المطلوبة أكبر من المتاحة في المخزن للصنف " + product
                + " في مخزن " + warehouse
                + ". الكمية المطلوبة: " + format(requestedQuantity)
                + "، والكمية المتاحة: " + format(availableQuantity) + ".";
    }

    private static String format(BigDecimal value) {
        if (value == null) return "0";
        return value.stripTrailingZeros().toPlainString();
    }

    public Long getProductId() {
        return productId;
    }

    public Long getWarehouseId() {
        return warehouseId;
    }

    public String getProductName() {
        return productName;
    }

    public String getWarehouseName() {
        return warehouseName;
    }

    public BigDecimal getRequestedQuantity() {
        return requestedQuantity;
    }

    public BigDecimal getAvailableQuantity() {
        return availableQuantity;
    }
}
