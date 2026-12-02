package com.baba.backup;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

interface BackupLock {
    AutoCloseable tryAcquire() throws Exception;
}

final class MysqlBackupLock implements BackupLock {
    private static final Logger log = LoggerFactory.getLogger(MysqlBackupLock.class);
    private static final String LOCK_NAME = "baba_full_backup";
    private static final long KEEP_ALIVE_SECONDS = 60;
    private final DataSource source;

    MysqlBackupLock(DataSource source) { this.source = source; }

    @Override public AutoCloseable tryAcquire() throws SQLException {
        Connection connection = source.getConnection();
        boolean acquired = false;
        try {
            acquired = acquire(connection);
        } finally {
            if (!acquired) closeQuietly(connection);
        }
        if (!acquired) return null;
        ScheduledExecutorService keepAlive = Executors.newSingleThreadScheduledExecutor(task -> {
            Thread thread = new Thread(task, "backup-lock-keepalive");
            thread.setDaemon(true);
            return thread;
        });
        keepAlive.scheduleWithFixedDelay(() -> ping(connection), KEEP_ALIVE_SECONDS, KEEP_ALIVE_SECONDS, TimeUnit.SECONDS);
        return () -> {
            keepAlive.shutdownNow();
            release(connection);
        };
    }

    private static boolean acquire(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("SELECT GET_LOCK('" + LOCK_NAME + "', 0)")) {
            return result.next() && result.getInt(1) == 1;
        }
    }

    private static void ping(Connection connection) {
        synchronized (connection) {
            try (Statement statement = connection.createStatement();
                 ResultSet result = statement.executeQuery("SELECT 1")) {
                result.next();
            } catch (SQLException error) {
                log.warn("Backup lock keep-alive failed: {}", error.getClass().getSimpleName());
            }
        }
    }

    private static void release(Connection connection) {
        synchronized (connection) {
            try (Statement statement = connection.createStatement();
                 ResultSet result = statement.executeQuery("SELECT RELEASE_LOCK('" + LOCK_NAME + "')")) {
                result.next();
            } catch (SQLException error) {
                log.debug("Backup lock release failed, closing the connection releases it: {}", error.getClass().getSimpleName());
            } finally {
                closeQuietly(connection);
            }
        }
    }

    private static void closeQuietly(Connection connection) {
        try {
            connection.close();
        } catch (SQLException error) {
            log.debug("Closing the backup lock connection failed: {}", error.getClass().getSimpleName());
        }
    }
}
