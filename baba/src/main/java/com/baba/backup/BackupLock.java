package com.baba.backup;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import javax.sql.DataSource;

interface BackupLock {
    AutoCloseable tryAcquire() throws Exception;
}

final class MysqlBackupLock implements BackupLock {
    private final DataSource source;
    MysqlBackupLock(DataSource source) { this.source = source; }

    @Override public AutoCloseable tryAcquire() throws SQLException {
        Connection connection = source.getConnection();
        try (var statement = connection.prepareStatement("SELECT GET_LOCK('baba_full_backup', 0)")) {
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next() || result.getInt(1) != 1) { connection.close(); return null; }
            }
        } catch (SQLException ex) { connection.close(); throw ex; }
        return () -> {
            try (var statement = connection.prepareStatement("SELECT RELEASE_LOCK('baba_full_backup')")) {
                statement.executeQuery().close();
            } catch (SQLException ignored) {
                // Closing the connection also releases its advisory lock.
            } finally {
                try { connection.close(); } catch (SQLException ignored) { /* pool handles a broken connection */ }
            }
        };
    }
}
