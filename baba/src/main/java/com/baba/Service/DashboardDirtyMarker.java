package com.baba.Service;

import com.baba.entity.Customer;
import com.baba.entity.Invoice;
import com.baba.entity.InvoiceItem;
import com.baba.entity.StockReturnWaste;
import com.baba.entity.Transaction;
import org.hibernate.SharedSessionContract;
import jakarta.annotation.PostConstruct;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.event.service.spi.EventListenerRegistry;
import org.hibernate.event.spi.EventType;
import org.hibernate.event.spi.PostDeleteEvent;
import org.hibernate.event.spi.PostDeleteEventListener;
import org.hibernate.event.spi.PostInsertEvent;
import org.hibernate.event.spi.PostInsertEventListener;
import org.hibernate.event.spi.PostUpdateEvent;
import org.hibernate.event.spi.PostUpdateEventListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Set;

/**
 * Marks the dashboard aggregate dirty whenever an entity that can change
 * a dashboard number (Invoice, InvoiceItem, Transaction,
 * StockReturnWaste, Customer) is inserted, updated or deleted.
 *
 * <p>Implemented as Hibernate post-insert/update/delete event listeners
 * registered on the SessionFactory, so the dirty-mark always runs
 * on the writing session's own connection inside the writing transaction
 * (the event carries that session): the flag survives a restart between
 * write and rebuild, a rebuild locking the aggregate row cannot clear
 * the flag before the write commits, and the generation bump lets a
 * rebuild detect writes that landed while it computed. One mark per
 * transaction is enough. (An earlier interceptor version obtained an
 * EntityManager from the container, which was not guaranteed to be the
 * writing session; its dirty-mark could commit separately and be
 * cleared by a rebuild that computed before the write itself committed,
 * leaving stale numbers.)
 *
 * <p>The registered callback (cache invalidation + delayed rebuild) is
 * invoked immediately rather than after commit, because registering an
 * after-commit callback from inside a flush that is itself part of
 * commit can miss it; a rollback only costs one extra rebuild, and the
 * generation-validated cache cannot serve stale numbers.
 *
 * <p>If the aggregate table does not exist yet (deployment SQL not
 * applied), marking is skipped silently and the dashboard falls back
 * to live computation, exactly as before this feature.
 */
@Component
public class DashboardDirtyMarker implements
        PostInsertEventListener, PostUpdateEventListener, PostDeleteEventListener {

    private final org.springframework.beans.factory.ObjectProvider<EntityManagerFactory> entityManagerFactoryProvider;

    public DashboardDirtyMarker(
            org.springframework.beans.factory.ObjectProvider<EntityManagerFactory> entityManagerFactoryProvider) {
        this.entityManagerFactoryProvider = entityManagerFactoryProvider;
    }

    private static final Logger log = LoggerFactory.getLogger(DashboardDirtyMarker.class);
    private static final Set<Class<?>> AFFECTING = Set.of(
            Invoice.class, InvoiceItem.class, Transaction.class, StockReturnWaste.class, Customer.class);

    private volatile Runnable writeCallback;

    /** Called by DashboardSummaryService of the same context. */
    public void setWriteCallback(Runnable callback) {
        this.writeCallback = callback;
    }

    @PostConstruct
    void registerListeners() {
        SessionFactoryImplementor sessionFactory = entityManagerFactoryProvider.getObject()
                .unwrap(SessionFactoryImplementor.class);
        EventListenerRegistry registry = sessionFactory.getServiceRegistry()
                .getService(EventListenerRegistry.class);
        registry.appendListeners(EventType.POST_INSERT, this);
        registry.appendListeners(EventType.POST_UPDATE, this);
        registry.appendListeners(EventType.POST_DELETE, this);
    }

    @Override
    public void onPostInsert(PostInsertEvent event) {
        onChange(event.getEntity(), event.getSession());
    }

    @Override
    public void onPostUpdate(PostUpdateEvent event) {
        onChange(event.getEntity(), event.getSession());
    }

    @Override
    public void onPostDelete(PostDeleteEvent event) {
        onChange(event.getEntity(), event.getSession());
    }

    private void onChange(Object entity, SharedSessionContract session) {
        if (entity == null || !AFFECTING.contains(entity.getClass())) {
            return;
        }
        // One dirty-mark per transaction, however many affecting
        // entities it writes. The bound resource holds this
        // transaction's synchronization; a stale resource from a
        // completed transaction is not in the current list.
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            Object bound = TransactionSynchronizationManager.getResource(DashboardDirtyMarker.class);
            boolean alreadyMarked = bound != null && TransactionSynchronizationManager.getSynchronizations()
                    .stream().anyMatch(s -> s == bound);
            if (alreadyMarked) {
                return;
            }
            TransactionSynchronization sync = new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    TransactionSynchronizationManager.unbindResourceIfPossible(DashboardDirtyMarker.class);
                }
            };
            TransactionSynchronizationManager.bindResource(DashboardDirtyMarker.class, sync);
            TransactionSynchronizationManager.registerSynchronization(sync);
        }
        markDirty(session);
        Runnable callback = writeCallback;
        if (callback != null) {
            callback.run();
        }
    }

    private void markDirty(SharedSessionContract session) {
        session.doWork(connection -> {
            try (PreparedStatement update = connection.prepareStatement(
                    "UPDATE dashboard_aggregate SET dirty = 1, generation = generation + 1 WHERE id = 1")) {
                if (update.executeUpdate() == 0) {
                    try (PreparedStatement insert = connection.prepareStatement(
                            "INSERT INTO dashboard_aggregate (id, dirty, generation, monthly_year, big_customers, medium_customers, retail_invoice_count, sales_before_discount, total_discount, total_sales, total_paid, total_received, total_disbursed, total_returns, outstanding, big_sales, medium_sales, retail_sales, total_stock_loss, monthly_1, monthly_2, monthly_3, monthly_4, monthly_5, monthly_6, monthly_7, monthly_8, monthly_9, monthly_10, monthly_11, monthly_12) VALUES (1, 1, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0)")) {
                        insert.executeUpdate();
                    } catch (SQLException duplicate) {
                        update.executeUpdate();
                    }
                }
            } catch (SQLException e) {
                if (isMissingTable(e)) {
                    log.debug("dashboard_aggregate not available yet: {}", e.getMessage());
                } else {
                    // Never silently lose a dirty-mark: that would leave
                    // stale dashboard numbers. Failing the write is better.
                    throw new IllegalStateException("Could not mark dashboard aggregate dirty", e);
                }
            }
        });
    }

    private boolean isMissingTable(SQLException e) {
        // MySQL 1146 / SQLState 42S02, H2 42102.
        return e.getErrorCode() == 1146 || e.getErrorCode() == 42102
                || "42S02".equals(e.getSQLState());
    }
}
