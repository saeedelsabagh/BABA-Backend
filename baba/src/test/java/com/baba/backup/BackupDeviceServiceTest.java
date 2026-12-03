package com.baba.backup;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.baba.entity.User;
import com.baba.enums.Role;
import com.baba.repository.UserRepository;
import jakarta.servlet.http.Cookie;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

class BackupDeviceServiceTest {
    @TempDir Path temp;
    private static final String NAME = "baba-20260101T230000Z-00000000000000000000000000000000.sql.gz";

    @Test void completionRequiresFullStreamAndSameDeviceCannotClaimAgain() throws Exception {
        var db = new DriverManagerDataSource("jdbc:h2:mem:backup_devices_test;MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "");
        var jdbc = new JdbcTemplate(db);
        jdbc.execute("DROP TABLE IF EXISTS backup_downloads");
        jdbc.execute("DROP TABLE IF EXISTS backup_devices");
        jdbc.execute("DROP TABLE IF EXISTS app_users");
        jdbc.execute("CREATE TABLE app_users(id BIGINT PRIMARY KEY)");
        jdbc.update("INSERT INTO app_users(id) VALUES(1)");
        jdbc.execute("CREATE TABLE backup_devices(id VARCHAR(36) PRIMARY KEY,admin_user_id BIGINT,original_admin_user_id BIGINT NOT NULL,token_hash VARCHAR(64) UNIQUE,auto_download BOOLEAN DEFAULT FALSE,created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,last_seen_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,FOREIGN KEY(admin_user_id) REFERENCES app_users(id) ON DELETE SET NULL)");
        jdbc.execute("CREATE TABLE backup_downloads(device_id VARCHAR(36),backup_name VARCHAR(96),claim_token VARCHAR(36),status VARCHAR(16),size_bytes BIGINT,sha256 VARCHAR(64),claimed_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,download_started_at TIMESTAMP,served_at TIMESTAMP,completed_at TIMESTAMP,PRIMARY KEY(device_id,backup_name),FOREIGN KEY(device_id) REFERENCES backup_devices(id) ON DELETE RESTRICT)");
        var user = new User("Admin", "admin@example.test", "hash", Role.ADMIN);
        ReflectionTestUtils.setField(user, "id", 1L);
        UserRepository users = mock(UserRepository.class);
        when(users.findByEmail("admin@example.test")).thenReturn(Optional.of(user));
        var auth = new UsernamePasswordAuthenticationToken("admin@example.test", null);
        var request = new MockHttpServletRequest();
        Path exe = Files.createFile(temp.resolve("mysqldump"));
        exe.toFile().setExecutable(true);
        var settings = new BackupSettings(temp, exe, "jdbc:mysql://localhost/test", "user", "password",
                "https://r2.example.test", "access", "secret", "baba", "auto", 7, Duration.ofMinutes(1));
        BackupStore store = new BackupStore() {
            public void uploadAndVerify(String key, Path file, long size, String sha256) {}
            public List<String> listKeys() { return List.of(BackupService.PREFIX + NAME); }
            public void delete(String key) {}
            public VerifiedObject describe(String key) { return new VerifiedObject(4, "0".repeat(64)); }
            public InputStream open(String key) { return new ByteArrayInputStream(new byte[4]); }
        };
        var service = new BackupDeviceService(jdbc, users, new BackupCatalog(settings, store));
        String token = service.register(auth, request).token();
        assertNotNull(token);
        request.setCookies(new Cookie(BackupDeviceService.COOKIE, token));
        var device = service.require(auth, request);
        assertEquals(1L, jdbc.queryForObject("SELECT original_admin_user_id FROM backup_devices WHERE id=?", Long.class, device.id()));
        assertEquals(1, service.pending(device).size());
        var claim = service.claim(device, NAME);
        assertEquals(claim.token(), service.claim(device, NAME).token());
        var premature = assertThrows(ResponseStatusException.class, () ->
                service.complete(device, NAME, claim.token(), claim.sizeBytes(), claim.sha256()));
        assertEquals(HttpStatus.CONFLICT, premature.getStatusCode());
        service.startStream(device, NAME, claim.token());
        assertThrows(ResponseStatusException.class, () -> service.startStream(device, NAME, claim.token()));
        service.served(device, NAME, claim.token());
        service.complete(device, NAME, claim.token(), claim.sizeBytes(), claim.sha256());
        service.complete(device, NAME, claim.token(), claim.sizeBytes(), claim.sha256());
        assertThrows(ResponseStatusException.class, () -> service.complete(device, NAME, claim.token(),
                claim.sizeBytes(), "f".repeat(64)));
        assertEquals("COMPLETED", service.claimState(device, NAME, claim.token()).status());
        assertTrue(service.pending(device).isEmpty());
        assertThrows(ResponseStatusException.class, () -> service.claim(device, NAME));
        jdbc.update("DELETE FROM app_users WHERE id=1");
        assertNull(jdbc.queryForObject("SELECT admin_user_id FROM backup_devices WHERE id=?", Long.class, device.id()));
        assertEquals(1L, jdbc.queryForObject("SELECT original_admin_user_id FROM backup_devices WHERE id=?", Long.class, device.id()));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM backup_downloads WHERE device_id=?", Integer.class, device.id()));
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> jdbc.update("DELETE FROM backup_devices WHERE id=?", device.id()));
    }

    @Test void releaseCanBeRetriedWithoutReleasingAnotherClaim() throws Exception {
        var db = new DriverManagerDataSource("jdbc:h2:mem:backup_release_test;MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "");
        var jdbc = new JdbcTemplate(db);
        jdbc.execute("CREATE TABLE backup_downloads(device_id VARCHAR(36),backup_name VARCHAR(96),claim_token VARCHAR(36),status VARCHAR(16),size_bytes BIGINT,sha256 VARCHAR(64),claimed_at TIMESTAMP,download_started_at TIMESTAMP,served_at TIMESTAMP,completed_at TIMESTAMP,PRIMARY KEY(device_id,backup_name))");
        var device = new BackupDeviceService.Device("device", false);
        var service = new BackupDeviceService(jdbc, mock(UserRepository.class), mock(BackupCatalog.class));
        String oldToken = "00000000-0000-0000-0000-000000000001";
        String newToken = "00000000-0000-0000-0000-000000000002";
        jdbc.update("INSERT INTO backup_downloads(device_id,backup_name,claim_token,status,size_bytes,sha256) VALUES(?,?,?,'IN_PROGRESS',1,?)",
                device.id(), NAME, oldToken, "0".repeat(64));
        service.release(device, NAME, oldToken);
        service.release(device, NAME, oldToken);
        assertEquals("MISSING", service.claimState(device, NAME, oldToken).status());
        jdbc.update("INSERT INTO backup_downloads(device_id,backup_name,claim_token,status,size_bytes,sha256) VALUES(?,?,?,'IN_PROGRESS',1,?)",
                device.id(), NAME, newToken, "0".repeat(64));
        assertThrows(ResponseStatusException.class, () -> service.release(device, NAME, oldToken));
        assertEquals("IN_PROGRESS", service.claimState(device, NAME, newToken).status());
    }
}
