package com.baba.enums;

public enum TransactionType {
    INCOME,
    EXPENSE,
    CUSTOMER_PAYMENT,
    SUPPLIER_PAYMENT,
    CUSTOMER_REFUND,
    SUPPLIER_REFUND,
    CUSTOMER_ADVANCE,
    SUPPLIER_ADVANCE;

    public boolean isIncoming() {
        return this == INCOME || this == CUSTOMER_PAYMENT || this == SUPPLIER_REFUND
                || this == CUSTOMER_ADVANCE;
    }

    public boolean isOutgoing() { return !isIncoming(); }

    public static java.util.List<TransactionType> incomingTypes() {
        return java.util.Arrays.stream(values()).filter(TransactionType::isIncoming).toList();
    }

    public static java.util.List<TransactionType> outgoingTypes() {
        return java.util.Arrays.stream(values()).filter(TransactionType::isOutgoing).toList();
    }
}
