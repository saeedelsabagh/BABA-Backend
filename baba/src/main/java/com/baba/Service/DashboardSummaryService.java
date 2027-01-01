package com.baba.Service;

import com.baba.entity.DashboardAggregate;
import com.baba.enums.CustomerCategory;
import com.baba.enums.InvoiceType;
import com.baba.enums.StockOperationType;
import com.baba.enums.TransactionType;
import com.baba.repository.CustomerRepository;
import com.baba.repository.DashboardAggregateRepository;
import com.baba.repository.InvoiceItemRepository;
import com.baba.repository.InvoiceRepository;
import com.baba.repository.StockReturnWasteRepository;
import com.baba.repository.TransactionRepository;
import com.baba.time.CairoTime;
import jakarta.annotation.PostConstruct;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.hibernate.Session;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Dashboard numbers, served from the single-row {@code dashboard_aggregate}
 * table behind a 30-second in-memory cache.
 *
 * <p>Semantics:
 * <ul>
 *   <li>Every write that can change a dashboard number (invoice, invoice
 *       item, transaction, return/waste, customer) marks the aggregate
 *       dirty inside its own transaction (see {@link DashboardDirtyMarker})
 *       and, after commit, invalidates the cache and schedules a rebuild.
 *       The aggregate therefore reflects each affecting operation shortly
 *       after it commits, and a dashboard open never serves numbers older
 *       than the last committed affecting write: if the row is still dirty
 *       when the dashboard is opened, the rebuild happens synchronously
 *       before answering.</li>
 *   <li>The 30-second cache only skips re-reading the aggregate row; it is
 *       invalidated on every affecting commit, so it cannot serve stale
 *       numbers after a write.</li>
 *   <li>A rebuild recomputes from the source tables with exactly the same
 *       queries/semantics as the previous live computation and only clears
 *       the dirty flag if no newer write (higher generation) landed while
 *       it computed; otherwise it recomputes again. Rebuilds are serialized
 *       in this JVM and the generation check makes concurrent writes safe.</li>
 *   <li>Monthly sales belong to the current calendar year; a year change
 *       makes the stored row stale and triggers a rebuild.</li>
 *   <li>If the aggregate table does not exist yet (deployment SQL not
 *       applied), the summary is computed live exactly as before, so
 *       deployment order cannot break the dashboard.</li>
 * </ul>
 */
@Service
public class DashboardSummaryService {

    private static final Logger log = LoggerFactory.getLogger(DashboardSummaryService.class);
    static final Duration CACHE_TTL = Duration.ofSeconds(30);

    private final InvoiceRepository invoiceRepository;
    private final TransactionRepository transactionRepository;
    private final InvoiceItemRepository invoiceItemRepository;
    private final CustomerRepository customerRepository;
    private final StockReturnWasteRepository stockReturnWasteRepository;
    private final DashboardAggregateRepository aggregateRepository;
    private final DashboardDirtyMarker dirtyMarker;
    private final TransactionTemplate transactionTemplate;

    @PersistenceContext
    private EntityManager entityManager;

    private final Object rebuildLock = new Object();
    private final java.util.concurrent.ScheduledExecutorService rebuildExecutor =
            Executors.newSingleThreadScheduledExecutor(r -> {
                Thread thread = new Thread(r, "dashboard-aggregate-rebuild");
                thread.setDaemon(true);
                return thread;
            });
    private final AtomicBoolean rebuildScheduled = new AtomicBoolean(false);

    private volatile CachedSummary cache;
    private final java.util.concurrent.atomic.AtomicLong cacheEpoch = new java.util.concurrent.atomic.AtomicLong();

    private record CachedSummary(Map<String, Object> summary, long expiresAtMillis, long generation) {
    }

    public DashboardSummaryService(InvoiceRepository invoiceRepository,
                                   TransactionRepository transactionRepository,
                                   InvoiceItemRepository invoiceItemRepository,
                                   CustomerRepository customerRepository,
                                   StockReturnWasteRepository stockReturnWasteRepository,
                                   DashboardAggregateRepository aggregateRepository,
                                   DashboardDirtyMarker dirtyMarker,
                                   PlatformTransactionManager transactionManager) {
        this.invoiceRepository = invoiceRepository;
        this.transactionRepository = transactionRepository;
        this.invoiceItemRepository = invoiceItemRepository;
        this.customerRepository = customerRepository;
        this.stockReturnWasteRepository = stockReturnWasteRepository;
        this.aggregateRepository = aggregateRepository;
        this.dirtyMarker = dirtyMarker;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    @PostConstruct
    void wireInvalidation() {
        dirtyMarker.setWriteCallback(() -> {
            cacheEpoch.incrementAndGet();
            cache = null;
            scheduleRebuild();
        });
        // Self-heal: a database restore or direct SQL edit bypasses the
        // dirty-marking listeners, so rebuild from the source tables
        // every five minutes regardless of the dirty flag.
        rebuildExecutor.scheduleWithFixedDelay(() -> {
            try {
                synchronized (rebuildLock) {
                    rebuildLocked();
                    cache = null;
                }
            } catch (RuntimeException e) {
                log.debug("Dashboard aggregate periodic rebuild skipped", e);
            }
        }, 5, 5, java.util.concurrent.TimeUnit.MINUTES);
    }

    /** Backfill on startup: build the aggregate if it is missing or dirty. */
    @EventListener(ApplicationReadyEvent.class)
    public void initializeAggregate() {
        scheduleRebuild();
    }

    public Map<String, Object> getSummary() {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            // Called inside a writing transaction (not the HTTP flow):
            // compute live in that transaction so uncommitted writes are
            // reflected exactly as before, and never cache the result.
            return transactionTemplate.execute(status -> computeSummary());
        }
        DashboardAggregate aggregate;
        try {
            aggregate = readAggregate();
        } catch (RuntimeException e) {
            // Aggregate table missing (SQL not applied yet): live compute.
            log.debug("dashboard_aggregate unavailable, computing live", e);
            return transactionTemplate.execute(status -> computeSummary());
        }
        if (aggregate != null && !aggregate.isDirty()
                && aggregate.getMonthlyYear() == CairoTime.currentYear()) {
            CachedSummary cached = cache;
            if (cached != null && cached.generation() == aggregate.getGeneration()
                    && System.currentTimeMillis() < cached.expiresAtMillis()) {
                return copyOf(cached.summary());
            }
            Map<String, Object> summary = toSummary(aggregate);
            cache = new CachedSummary(copyOf(summary),
                    System.currentTimeMillis() + CACHE_TTL.toMillis(), aggregate.getGeneration());
            return summary;
        }
        synchronized (rebuildLock) {
            DashboardAggregate fresh = readAggregate();
            if (fresh != null && !fresh.isDirty()
                    && fresh.getMonthlyYear() == CairoTime.currentYear()) {
                Map<String, Object> summary = toSummary(fresh);
                cache = new CachedSummary(copyOf(summary),
                        System.currentTimeMillis() + CACHE_TTL.toMillis(), fresh.getGeneration());
                return summary;
            }
            Map<String, Object> summary;
            try {
                summary = rebuildLocked();
            } catch (RuntimeException e) {
                if (isMissingAggregateTable(e)) {
                    // Table dropped/not applied yet: compute live.
                    return transactionTemplate.execute(status -> computeSummary());
                }
                throw e;
            }
            DashboardAggregate stored = readAggregate();
            if (stored != null && !stored.isDirty()) {
                cache = new CachedSummary(copyOf(summary),
                        System.currentTimeMillis() + CACHE_TTL.toMillis(), stored.getGeneration());
            } else {
                cache = null;
            }
            return summary;
        }
    }

    /** Forces a full rebuild from the source tables and refreshes the cache. */
    public Map<String, Object> rebuild() {
        synchronized (rebuildLock) {
            Map<String, Object> summary = rebuildLocked();
            cache = null;
            return summary;
        }
    }

    /** Test/ops hook: drops the in-memory cache without touching the table. */
    public void invalidateCache() {
        cacheEpoch.incrementAndGet();
        cache = null;
    }

    private void scheduleRebuild() {
        if (!rebuildScheduled.compareAndSet(false, true)) {
            return;
        }
        rebuildExecutor.schedule(() -> {
            try {
                synchronized (rebuildLock) {
                    // Only rebuild when actually needed; a concurrent
                    // getSummary()/rebuild() may have done it already.
                    // Loop: a write landing during a rebuild re-marks
                    // dirty but cannot schedule (this task holds the
                    // flag), so re-check instead of leaving it dirty.
                    for (int i = 0; i < 10; i++) {
                        DashboardAggregate aggregate = readAggregate();
                        if (aggregate != null && !aggregate.isDirty()
                                && aggregate.getMonthlyYear() == CairoTime.currentYear()) {
                            break;
                        }
                        rebuildLocked();
                        cache = null;
                    }
                }
            } catch (RuntimeException e) {
                // Table may not exist yet, or a transient DB error: the next
                // dashboard open rebuilds synchronously (or computes live).
                log.warn("Dashboard aggregate background rebuild failed; will retry on next read", e);
            } finally {
                rebuildScheduled.set(false);
            }
        }, 1, java.util.concurrent.TimeUnit.SECONDS);
    }

    private boolean isMissingAggregateTable(Throwable e) {
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            String message = String.valueOf(cause.getMessage()).toLowerCase();
            if (message.contains("dashboard_aggregate")
                    && (message.contains("doesn't exist") || message.contains("not found")
                    || message.contains("unknown table"))) {
                return true;
            }
            if (cause instanceof java.sql.SQLException sql
                    && (sql.getErrorCode() == 1146 || sql.getErrorCode() == 42102
                    || "42S02".equals(sql.getSQLState()))) {
                return true;
            }
        }
        return false;
    }

    private DashboardAggregate readAggregate() {
        return transactionTemplate.execute(status -> {
            entityManager.clear();
            return aggregateRepository.findById(DashboardAggregate.SINGLETON_ID).orElse(null);
        });
    }

    /**
     * Recomputes and stores the aggregate. Caller must hold rebuildLock.
     * Retries while concurrent writes keep bumping the generation.
     */
    private Map<String, Object> rebuildLocked() {
        for (int attempt = 0; attempt < 10; attempt++) {
            Boolean stored;
            try {
                stored = transactionTemplate.execute(status -> {
                lockAggregateRow();
                entityManager.clear();
                DashboardAggregate aggregate = aggregateRepository
                        .findById(DashboardAggregate.SINGLETON_ID).orElse(null);
                long generationAtStart = aggregate == null ? 0L : aggregate.getGeneration();
                int year = CairoTime.currentYear();
                Map<String, Object> summary = computeSummary(year);
                if (aggregate == null) {
                    aggregate = new DashboardAggregate();
                    aggregate.setGeneration(generationAtStart);
                }
                applySummary(aggregate, summary);
                aggregate.setDirty(false);
                aggregate.setMonthlyYear(year);
                aggregate.setUpdatedAt(CairoTime.now());
                aggregateRepository.saveAndFlush(aggregate);
                // The flush above is optimistic-lock checked against
                // the generation loaded at the start: if a write bumped
                // the generation while we computed, the flush fails and
                // we retry instead of overwriting its dirty flag. A
                // write arriving after the flush blocks on the row lock
                // until this transaction commits, then marks dirty.
                lastComputedSummary = summary;
                return true;
                });
            } catch (org.springframework.orm.ObjectOptimisticLockingFailureException
                     | jakarta.persistence.OptimisticLockException
                     | org.hibernate.StaleStateException stale) {
                // Aggregate row changed/was removed mid-rebuild: retry fresh.
                continue;
            }
            if (Boolean.TRUE.equals(stored)) {
                return lastComputedSummary;
            }
        }
        // Extremely write-heavy: serve the last computed numbers; the row
        // stays dirty so the next open rebuilds again.
        log.warn("Dashboard aggregate rebuild kept racing concurrent writes; serving last computed summary");
        return lastComputedSummary != null ? lastComputedSummary
                : transactionTemplate.execute(status -> computeSummary());
    }

    private volatile Map<String, Object> lastComputedSummary;

    /**
     * Locks the aggregate row for the whole rebuild transaction.
     * Writers' dirty-marks update this row, so they either committed
     * before the lock (and are included in the computation) or block
     * until the rebuild commits and then re-mark it dirty. No write
     * can slip between computation and store.
     */
    private void lockAggregateRow() {
        if (!aggregateRepository.lockSingletonRow().isEmpty()) {
            return;
        }
        try {
            aggregateRepository.insertSingletonRow();
        } catch (RuntimeException duplicate) {
            // A concurrent writer inserted the row first; lock it now.
            aggregateRepository.lockSingletonRow();
        }
    }

    private void applySummary(DashboardAggregate aggregate, Map<String, Object> summary) {
        aggregate.setBigCustomers(((Number) summary.get("bigCustomers")).longValue());
        aggregate.setMediumCustomers(((Number) summary.get("mediumCustomers")).longValue());
        aggregate.setRetailInvoiceCount(((Number) summary.get("retailInvoiceCount")).longValue());
        aggregate.setSalesBeforeDiscount((BigDecimal) summary.get("salesBeforeDiscount"));
        aggregate.setTotalDiscount((BigDecimal) summary.get("totalDiscount"));
        aggregate.setTotalSales((BigDecimal) summary.get("totalSales"));
        aggregate.setTotalPaid((BigDecimal) summary.get("totalPaid"));
        aggregate.setTotalReceived((BigDecimal) summary.get("totalReceived"));
        aggregate.setTotalDisbursed((BigDecimal) summary.get("totalDisbursed"));
        aggregate.setTotalReturns((BigDecimal) summary.get("totalReturns"));
        aggregate.setOutstanding((BigDecimal) summary.get("outstanding"));
        aggregate.setBigSales((BigDecimal) summary.get("bigSales"));
        aggregate.setMediumSales((BigDecimal) summary.get("mediumSales"));
        aggregate.setRetailSales((BigDecimal) summary.get("retailSales"));
        aggregate.setTotalStockLoss((BigDecimal) summary.get("totalStockLoss"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> monthly = (List<Map<String, Object>>) summary.get("monthlySales");
        BigDecimal[] values = new BigDecimal[12];
        for (int i = 0; i < 12; i++) {
            values[i] = (BigDecimal) monthly.get(i).get("value");
        }
        aggregate.setMonthlyValues(values);
    }

    private Map<String, Object> toSummary(DashboardAggregate aggregate) {
        List<Map<String, Object>> monthlySales = new ArrayList<>();
        BigDecimal[] monthly = aggregate.monthlyValues();
        for (int i = 0; i < 12; i++) {
            monthlySales.add(Map.of("month", i + 1, "value", zero(monthly[i])));
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("bigCustomers", aggregate.getBigCustomers());
        result.put("mediumCustomers", aggregate.getMediumCustomers());
        result.put("retailInvoiceCount", aggregate.getRetailInvoiceCount());
        result.put("salesBeforeDiscount", zero(aggregate.getSalesBeforeDiscount()));
        result.put("totalDiscount", zero(aggregate.getTotalDiscount()));
        result.put("totalSales", zero(aggregate.getTotalSales()));
        result.put("totalPaid", zero(aggregate.getTotalPaid()));
        result.put("totalReceived", zero(aggregate.getTotalReceived()));
        result.put("totalDisbursed", zero(aggregate.getTotalDisbursed()));
        result.put("cashDifference", zero(aggregate.getTotalReceived()).subtract(zero(aggregate.getTotalDisbursed())));
        result.put("totalReturns", zero(aggregate.getTotalReturns()));
        result.put("outstanding", zero(aggregate.getOutstanding()));
        result.put("bigSales", zero(aggregate.getBigSales()));
        result.put("mediumSales", zero(aggregate.getMediumSales()));
        result.put("retailSales", zero(aggregate.getRetailSales()));
        result.put("totalStockLoss", zero(aggregate.getTotalStockLoss()));
        result.put("monthlySales", monthlySales);
        return result;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> copyOf(Map<String, Object> summary) {
        Map<String, Object> copy = new LinkedHashMap<>(summary);
        List<Map<String, Object>> monthly = (List<Map<String, Object>>) summary.get("monthlySales");
        List<Map<String, Object>> monthlyCopy = new ArrayList<>();
        for (Map<String, Object> month : monthly) {
            monthlyCopy.add(new LinkedHashMap<>(month));
        }
        copy.put("monthlySales", monthlyCopy);
        return copy;
    }

    /**
     * The original live computation, unchanged in queries and semantics.
     * Must run inside a transaction. The customer-privacy filter is
     * disabled so background/startup rebuilds (no admin authentication in
     * scope) compute the same full numbers the admin-only dashboard
     * endpoint has always shown.
     */
    Map<String, Object> computeSummary() {
        return computeSummary(CairoTime.currentYear());
    }

    Map<String, Object> computeSummary(int currentYear) {
        entityManager.unwrap(Session.class).disableFilter("customerPrivacy");
        BigDecimal salesBeforeDiscount = BigDecimal.ZERO;
        BigDecimal totalDiscount = BigDecimal.ZERO;
        BigDecimal totalSales = BigDecimal.ZERO;
        BigDecimal totalPaid = zero(transactionRepository.dashboardInvoicePayments(
                TransactionType.incomingTypes(), TransactionType.outgoingTypes()));
        BigDecimal totalReceived = BigDecimal.ZERO;
        BigDecimal totalDisbursed = BigDecimal.ZERO;
        Map<Long, BigDecimal> customerBalances = new LinkedHashMap<>();
        Map<Long, BigDecimal> anonymousInvoiceBalances = new LinkedHashMap<>();
        BigDecimal bigSales = BigDecimal.ZERO;
        BigDecimal mediumSales = BigDecimal.ZERO;
        BigDecimal retailSales = BigDecimal.ZERO;
        long retailCount = 0;
        BigDecimal[] monthly = new BigDecimal[12];
        java.util.Arrays.fill(monthly, BigDecimal.ZERO);

        BigDecimal itemDiscount = zero(invoiceItemRepository.dashboardDiscountTotal());
        for (Object[] row : invoiceRepository.dashboardSalesByType()) {
            InvoiceType type = (InvoiceType) row[0];
            BigDecimal total = zero((BigDecimal) row[2]);
            salesBeforeDiscount = salesBeforeDiscount.add(zero((BigDecimal) row[3]));
            totalDiscount = totalDiscount.add(zero((BigDecimal) row[4]));
            totalSales = totalSales.add(total);
            if (type == InvoiceType.BIG_WHOLESALE) bigSales = bigSales.add(total);
            if (type == InvoiceType.MEDIUM_WHOLESALE) mediumSales = mediumSales.add(total);
            if (type == InvoiceType.SMALL_WHOLESALE) {
                retailSales = retailSales.add(total);
                retailCount += ((Number) row[1]).longValue();
            }
        }
        salesBeforeDiscount = salesBeforeDiscount.add(itemDiscount);
        totalDiscount = totalDiscount.add(itemDiscount);
        for (Object[] row : invoiceRepository.dashboardMonthlySales(
                LocalDateTime.of(currentYear, 1, 1, 0, 0),
                LocalDateTime.of(currentYear + 1, 1, 1, 0, 0))) {
            monthly[((Number) row[0]).intValue() - 1] = zero((BigDecimal) row[1]);
        }
        for (Object[] row : invoiceRepository.dashboardCustomerInvoiceBalances()) {
            addBalance(customerBalances, ((Number) row[0]).longValue(), zero((BigDecimal) row[1]));
        }
        for (Object[] row : invoiceRepository.dashboardAnonymousInvoiceBalances()) {
            anonymousInvoiceBalances.put(((Number) row[0]).longValue(), zero((BigDecimal) row[1]));
        }

        for (Object[] row : transactionRepository.dashboardCashFlow()) {
            BigDecimal amount = zero((BigDecimal) row[1]);
            boolean incoming = row[0] != null && ((TransactionType) row[0]).isIncoming();
            if (incoming) totalReceived = totalReceived.add(amount);
            else totalDisbursed = totalDisbursed.add(amount);
        }
        for (Object[] row : transactionRepository.dashboardCustomerBalances()) {
            BigDecimal change = row[1] != null && ((TransactionType) row[1]).isIncoming()
                    ? zero((BigDecimal) row[2]).negate() : zero((BigDecimal) row[2]);
            addBalance(customerBalances, ((Number) row[0]).longValue(), change);
        }
        for (Object[] row : transactionRepository.dashboardAnonymousInvoiceBalances()) {
            Long invoiceId = ((Number) row[0]).longValue();
            if (anonymousInvoiceBalances.containsKey(invoiceId)) {
                BigDecimal change = row[1] != null && ((TransactionType) row[1]).isIncoming()
                        ? zero((BigDecimal) row[2]).negate() : zero((BigDecimal) row[2]);
                addBalance(anonymousInvoiceBalances, invoiceId, change);
            }
        }
        for (Object[] row : stockReturnWasteRepository.dashboardCustomerCredits()) {
            addBalance(customerBalances, ((Number) row[0]).longValue(), zero((BigDecimal) row[1]).negate());
        }
        for (Object[] row : stockReturnWasteRepository.dashboardAnonymousInvoiceCredits()) {
            Long invoiceId = ((Number) row[0]).longValue();
            if (anonymousInvoiceBalances.containsKey(invoiceId)) {
                addBalance(anonymousInvoiceBalances, invoiceId, zero((BigDecimal) row[1]).negate());
            }
        }
        BigDecimal totalReturns = BigDecimal.ZERO;
        BigDecimal stockLoss = BigDecimal.ZERO;
        for (Object[] row : stockReturnWasteRepository.dashboardTotals()) {
            if (row[0] == StockOperationType.RETURN) totalReturns = zero((BigDecimal) row[1]);
            if (row[0] == StockOperationType.WASTE) stockLoss = zero((BigDecimal) row[1]);
        }

        List<Map<String, Object>> monthlySales = new ArrayList<>();
        for (int i = 0; i < monthly.length; i++) {
            monthlySales.add(Map.of("month", i + 1, "value", monthly[i]));
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("bigCustomers", customerRepository.countByCategoryAndIsVisibleTrue(CustomerCategory.BIG_WHOLESALE));
        result.put("mediumCustomers", customerRepository.countByCategoryAndIsVisibleTrue(CustomerCategory.MEDIUM_WHOLESALE));
        result.put("retailInvoiceCount", retailCount);
        result.put("salesBeforeDiscount", salesBeforeDiscount);
        result.put("totalDiscount", totalDiscount);
        result.put("totalSales", totalSales);
        result.put("totalPaid", totalPaid);
        result.put("totalReceived", totalReceived);
        result.put("totalDisbursed", totalDisbursed);
        result.put("cashDifference", totalReceived.subtract(totalDisbursed));
        result.put("totalReturns", totalReturns);
        BigDecimal outstanding = customerBalances.values().stream()
                .map(balance -> balance.max(BigDecimal.ZERO)).reduce(BigDecimal.ZERO, BigDecimal::add);
        outstanding = outstanding.add(anonymousInvoiceBalances.values().stream()
                .map(balance -> balance.max(BigDecimal.ZERO)).reduce(BigDecimal.ZERO, BigDecimal::add));
        result.put("outstanding", outstanding);
        result.put("bigSales", bigSales);
        result.put("mediumSales", mediumSales);
        result.put("retailSales", retailSales);
        result.put("totalStockLoss", stockLoss);
        result.put("monthlySales", monthlySales);
        return result;
    }

    private BigDecimal zero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private void addBalance(Map<Long, BigDecimal> balances, Long id, BigDecimal change) {
        balances.merge(id, change, BigDecimal::add);
    }
}
