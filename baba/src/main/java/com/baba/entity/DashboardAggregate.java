package com.baba.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Single-row aggregate of every number shown on the dashboard.
 *
 * <p>The row (id = 1) is rebuilt from the source tables whenever a write
 * that can change a dashboard number commits (see
 * {@code DashboardDirtyMarker} / {@code DashboardSummaryService}), so
 * {@code GET /api/dashboard/summary} reads ready numbers from this table
 * (behind a 30-second in-memory cache) instead of re-aggregating
 * invoices, transactions and returns on every open.
 *
 * <p>{@code dirty} is set inside the same transaction as the affecting
 * write and {@code generation} is incremented with it; a rebuild only
 * clears {@code dirty} when the generation it computed from is still
 * current, so a concurrent write can never be overwritten by stale
 * numbers. {@code monthlyYear} records which calendar year the twelve
 * monthly columns belong to.
 */
@Entity
@Table(name = "dashboard_aggregate")
public class DashboardAggregate {

    public static final long SINGLETON_ID = 1L;

    @Id
    private Long id = SINGLETON_ID;

    @Column(nullable = false)
    private boolean dirty = true;

    // Optimistic-lock version as well as the write generation: dirty
    // marks increment it via JDBC, so a rebuild that computed from an
    // older generation fails its flush instead of overwriting the
    // dirty flag of a write that landed while it computed.
    @Version
    @Column(nullable = false)
    private long generation = 0L;

    @Column(nullable = false)
    private int monthlyYear = 0;

    @Column
    private LocalDateTime updatedAt;

    @Column(nullable = false)
    private long bigCustomers = 0L;

    @Column(nullable = false)
    private long mediumCustomers = 0L;

    @Column(nullable = false)
    private long retailInvoiceCount = 0L;

    @Column(nullable = false, precision = 30, scale = 10)
    private BigDecimal salesBeforeDiscount = BigDecimal.ZERO;

    @Column(nullable = false, precision = 30, scale = 10)
    private BigDecimal totalDiscount = BigDecimal.ZERO;

    @Column(nullable = false, precision = 30, scale = 10)
    private BigDecimal totalSales = BigDecimal.ZERO;

    @Column(nullable = false, precision = 30, scale = 10)
    private BigDecimal totalPaid = BigDecimal.ZERO;

    @Column(nullable = false, precision = 30, scale = 10)
    private BigDecimal totalReceived = BigDecimal.ZERO;

    @Column(nullable = false, precision = 30, scale = 10)
    private BigDecimal totalDisbursed = BigDecimal.ZERO;

    @Column(nullable = false, precision = 30, scale = 10)
    private BigDecimal totalReturns = BigDecimal.ZERO;

    @Column(nullable = false, precision = 30, scale = 10)
    private BigDecimal outstanding = BigDecimal.ZERO;

    @Column(nullable = false, precision = 30, scale = 10)
    private BigDecimal bigSales = BigDecimal.ZERO;

    @Column(nullable = false, precision = 30, scale = 10)
    private BigDecimal mediumSales = BigDecimal.ZERO;

    @Column(nullable = false, precision = 30, scale = 10)
    private BigDecimal retailSales = BigDecimal.ZERO;

    @Column(nullable = false, precision = 30, scale = 10)
    private BigDecimal totalStockLoss = BigDecimal.ZERO;

    @Column(name = "monthly_1", nullable = false, precision = 30, scale = 10)
    private BigDecimal monthly1 = BigDecimal.ZERO;
    @Column(name = "monthly_2", nullable = false, precision = 30, scale = 10)
    private BigDecimal monthly2 = BigDecimal.ZERO;
    @Column(name = "monthly_3", nullable = false, precision = 30, scale = 10)
    private BigDecimal monthly3 = BigDecimal.ZERO;
    @Column(name = "monthly_4", nullable = false, precision = 30, scale = 10)
    private BigDecimal monthly4 = BigDecimal.ZERO;
    @Column(name = "monthly_5", nullable = false, precision = 30, scale = 10)
    private BigDecimal monthly5 = BigDecimal.ZERO;
    @Column(name = "monthly_6", nullable = false, precision = 30, scale = 10)
    private BigDecimal monthly6 = BigDecimal.ZERO;
    @Column(name = "monthly_7", nullable = false, precision = 30, scale = 10)
    private BigDecimal monthly7 = BigDecimal.ZERO;
    @Column(name = "monthly_8", nullable = false, precision = 30, scale = 10)
    private BigDecimal monthly8 = BigDecimal.ZERO;
    @Column(name = "monthly_9", nullable = false, precision = 30, scale = 10)
    private BigDecimal monthly9 = BigDecimal.ZERO;
    @Column(name = "monthly_10", nullable = false, precision = 30, scale = 10)
    private BigDecimal monthly10 = BigDecimal.ZERO;
    @Column(name = "monthly_11", nullable = false, precision = 30, scale = 10)
    private BigDecimal monthly11 = BigDecimal.ZERO;
    @Column(name = "monthly_12", nullable = false, precision = 30, scale = 10)
    private BigDecimal monthly12 = BigDecimal.ZERO;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public boolean isDirty() { return dirty; }
    public void setDirty(boolean dirty) { this.dirty = dirty; }
    public long getGeneration() { return generation; }
    public void setGeneration(long generation) { this.generation = generation; }
    public int getMonthlyYear() { return monthlyYear; }
    public void setMonthlyYear(int monthlyYear) { this.monthlyYear = monthlyYear; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
    public long getBigCustomers() { return bigCustomers; }
    public void setBigCustomers(long bigCustomers) { this.bigCustomers = bigCustomers; }
    public long getMediumCustomers() { return mediumCustomers; }
    public void setMediumCustomers(long mediumCustomers) { this.mediumCustomers = mediumCustomers; }
    public long getRetailInvoiceCount() { return retailInvoiceCount; }
    public void setRetailInvoiceCount(long retailInvoiceCount) { this.retailInvoiceCount = retailInvoiceCount; }
    public BigDecimal getSalesBeforeDiscount() { return salesBeforeDiscount; }
    public void setSalesBeforeDiscount(BigDecimal v) { this.salesBeforeDiscount = v; }
    public BigDecimal getTotalDiscount() { return totalDiscount; }
    public void setTotalDiscount(BigDecimal v) { this.totalDiscount = v; }
    public BigDecimal getTotalSales() { return totalSales; }
    public void setTotalSales(BigDecimal v) { this.totalSales = v; }
    public BigDecimal getTotalPaid() { return totalPaid; }
    public void setTotalPaid(BigDecimal v) { this.totalPaid = v; }
    public BigDecimal getTotalReceived() { return totalReceived; }
    public void setTotalReceived(BigDecimal v) { this.totalReceived = v; }
    public BigDecimal getTotalDisbursed() { return totalDisbursed; }
    public void setTotalDisbursed(BigDecimal v) { this.totalDisbursed = v; }
    public BigDecimal getTotalReturns() { return totalReturns; }
    public void setTotalReturns(BigDecimal v) { this.totalReturns = v; }
    public BigDecimal getOutstanding() { return outstanding; }
    public void setOutstanding(BigDecimal v) { this.outstanding = v; }
    public BigDecimal getBigSales() { return bigSales; }
    public void setBigSales(BigDecimal v) { this.bigSales = v; }
    public BigDecimal getMediumSales() { return mediumSales; }
    public void setMediumSales(BigDecimal v) { this.mediumSales = v; }
    public BigDecimal getRetailSales() { return retailSales; }
    public void setRetailSales(BigDecimal v) { this.retailSales = v; }
    public BigDecimal getTotalStockLoss() { return totalStockLoss; }
    public void setTotalStockLoss(BigDecimal v) { this.totalStockLoss = v; }

    public BigDecimal[] monthlyValues() {
        return new BigDecimal[]{monthly1, monthly2, monthly3, monthly4, monthly5, monthly6,
                monthly7, monthly8, monthly9, monthly10, monthly11, monthly12};
    }

    public void setMonthlyValues(BigDecimal[] values) {
        monthly1 = values[0]; monthly2 = values[1]; monthly3 = values[2]; monthly4 = values[3];
        monthly5 = values[4]; monthly6 = values[5]; monthly7 = values[6]; monthly8 = values[7];
        monthly9 = values[8]; monthly10 = values[9]; monthly11 = values[10]; monthly12 = values[11];
    }
}
