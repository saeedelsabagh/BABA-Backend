package com.baba.entity;


import com.baba.enums.StockOperationType;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDate;

@org.hibernate.annotations.Filter(name="customerPrivacy", condition="(:canSeePrivate = true or (not exists (select 1 from customers pc where pc.id = {alias}.customer_id and pc.admin_only = true) and not exists (select 1 from invoice_items pii join invoices pi on pi.id = pii.invoice_id join customers pc on pc.id = pi.customer_id where pii.id = {alias}.invoice_item_id and pc.admin_only = true)))", deduceAliasInjectionPoints=false)
@Entity
@Table(name = "stock_returns_waste", indexes = {
        @Index(name = "idx_returns_operation_date", columnList = "operation_date"),
        @Index(name = "idx_returns_warehouse_date", columnList = "warehouse_id, operation_date"),
        @Index(name = "idx_returns_customer", columnList = "customer_id"),
        @Index(name = "idx_returns_product", columnList = "product_id"),
        @Index(name = "idx_returns_invoice_item", columnList = "invoice_item_id")
})
public class StockReturnWaste {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 255)
    private String operationNumber;

    @Enumerated(EnumType.STRING)
    @Column(columnDefinition = "TEXT")
    private StockOperationType type;

    @ManyToOne(optional = false)
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    @ManyToOne(optional = false)
    @JoinColumn(name = "warehouse_id", nullable = false)
    private Warehouse warehouse;

    @ManyToOne
    @JoinColumn(name = "invoice_item_id")
    private InvoiceItem invoiceItem;

    @ManyToOne
    @JoinColumn(name = "customer_id")
    private Customer customer;

    @Column(columnDefinition = "TEXT")
    private String customerDisplayName;

    @Column(nullable = false, precision = 30, scale = 10)
    private BigDecimal quantity = BigDecimal.ZERO;

    @Column
    private LocalDate operationDate;

    @Column(nullable = false, precision = 30, scale = 10)
    private BigDecimal unitCost = BigDecimal.ZERO;

    @Column(nullable = false, precision = 30, scale = 10)
    private BigDecimal totalValue = BigDecimal.ZERO;

    @Column(nullable = false, precision = 30, scale = 10)
    private BigDecimal soldUnitPrice = BigDecimal.ZERO;

    @Column(nullable = false, precision = 30, scale = 10)
    private BigDecimal customerBalanceImpact = BigDecimal.ZERO;

    @Column(columnDefinition = "TEXT")
    private String referenceNumber;

    @Column(columnDefinition = "TEXT")
    private String notes;

    @OneToOne
    @JoinColumn(name = "movement_id", unique = true)
    private InventoryMovement movement;

    public Long getId() { return id; }
    public String getOperationNumber() { return operationNumber; }
    public StockOperationType getType() { return type; }
    public Product getProduct() { return product; }
    public Warehouse getWarehouse() { return warehouse; }
    public InvoiceItem getInvoiceItem() { return invoiceItem; }
    public Customer getCustomer() { return customer; }
    public String getCustomerDisplayName() { return customerDisplayName; }
    public BigDecimal getQuantity() { return quantity; }
    public LocalDate getOperationDate() { return operationDate; }
    public BigDecimal getUnitCost() { return unitCost; }
    public BigDecimal getTotalValue() { return totalValue; }
    public BigDecimal getSoldUnitPrice() { return soldUnitPrice; }
    public BigDecimal getCustomerBalanceImpact() { return customerBalanceImpact; }
    public String getReferenceNumber() { return referenceNumber; }
    public String getNotes() { return notes; }
    public InventoryMovement getMovement() { return movement; }
    public void setOperationNumber(String operationNumber) { this.operationNumber = operationNumber; }
    public void setType(StockOperationType type) { this.type = type; }
    public void setProduct(Product product) { this.product = product; }
    public void setWarehouse(Warehouse warehouse) { this.warehouse = warehouse; }
    public void setInvoiceItem(InvoiceItem invoiceItem) { this.invoiceItem = invoiceItem; }
    public void setCustomer(Customer customer) { this.customer = customer; }
    public void setCustomerDisplayName(String customerDisplayName) { this.customerDisplayName = customerDisplayName; }
    public void setQuantity(BigDecimal quantity) { this.quantity = quantity; }
    public void setOperationDate(LocalDate operationDate) { this.operationDate = operationDate; }
    public void setUnitCost(BigDecimal unitCost) { this.unitCost = unitCost; }
    public void setTotalValue(BigDecimal totalValue) { this.totalValue = totalValue; }
    public void setSoldUnitPrice(BigDecimal soldUnitPrice) { this.soldUnitPrice = soldUnitPrice; }
    public void setCustomerBalanceImpact(BigDecimal customerBalanceImpact) { this.customerBalanceImpact = customerBalanceImpact; }
    public void setReferenceNumber(String referenceNumber) { this.referenceNumber = referenceNumber; }
    public void setNotes(String notes) { this.notes = notes; }
    public void setMovement(InventoryMovement movement) { this.movement = movement; }
}
