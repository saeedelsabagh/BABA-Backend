package com.baba.repository;

import com.baba.entity.DashboardAggregate;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface DashboardAggregateRepository extends JpaRepository<DashboardAggregate, Long> {

    /**
     * Locks the singleton row on the caller's transaction connection.
     * Writers' dirty-marks update this row, so they either committed
     * before the lock (and are included in a rebuild's computation) or
     * block until the rebuild commits and then re-mark it dirty.
     */
    @Query(value = "SELECT id FROM dashboard_aggregate WHERE id = 1 FOR UPDATE", nativeQuery = true)
    List<Long> lockSingletonRow();

    @Modifying
    @Query(value = "INSERT INTO dashboard_aggregate (id, dirty, generation, monthly_year, big_customers, medium_customers, retail_invoice_count, sales_before_discount, total_discount, total_sales, total_paid, total_received, total_disbursed, total_returns, outstanding, big_sales, medium_sales, retail_sales, total_stock_loss, monthly_1, monthly_2, monthly_3, monthly_4, monthly_5, monthly_6, monthly_7, monthly_8, monthly_9, monthly_10, monthly_11, monthly_12) VALUES (1, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0)",
            nativeQuery = true)
    int insertSingletonRow();
}
