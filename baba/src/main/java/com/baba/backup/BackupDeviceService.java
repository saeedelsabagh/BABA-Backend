package com.baba.backup;

import com.baba.repository.UserRepository;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
@ConditionalOnProperty(name = "app.backup.management-enabled", havingValue = "true")
@ConditionalOnProperty(name = "app.backup.enabled", havingValue = "true")
public final class BackupDeviceService {
    static final String COOKIE = "BABA_BACKUP_DEVICE";
    record Device(String id, boolean autoDownload) {}
    record Registration(String token, Device device) {}
    public record Claim(String token, long sizeBytes, String sha256) {}
    public record ClaimState(String status, boolean served) {}

    private final JdbcTemplate jdbc;
    private final UserRepository users;
    private final BackupCatalog catalog;
    private final SecureRandom random = new SecureRandom();

    BackupDeviceService(JdbcTemplate jdbc, UserRepository users, BackupCatalog catalog) {
        this.jdbc = jdbc; this.users = users; this.catalog = catalog;
    }

    private long adminId(Authentication auth) {
        return users.findByEmail(auth.getName()).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.UNAUTHORIZED)).getId();
    }

    private static String sha(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.US_ASCII)));
        } catch (Exception error) { throw new IllegalStateException("Device hashing unavailable"); }
    }

    Registration register(Authentication auth, HttpServletRequest request) {
        Device current = existing(auth, request);
        if (current != null) return new Registration(null, current);
        byte[] bytes = new byte[32]; random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        String id = UUID.randomUUID().toString();
        long ownerId = adminId(auth);
        jdbc.update("INSERT INTO backup_devices(id,admin_user_id,original_admin_user_id,token_hash) VALUES(?,?,?,?)",
                id, ownerId, ownerId, sha(token));
        return new Registration(token, new Device(id, false));
    }

    private static String read(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) return null;
        for (Cookie cookie : cookies) if (COOKIE.equals(cookie.getName())) return cookie.getValue();
        return null;
    }

    private Device existing(Authentication auth, HttpServletRequest request) {
        String token = read(request);
        if (token == null || !token.matches("[A-Za-z0-9_-]{43}")) return null;
        List<Device> found = jdbc.query("SELECT id,auto_download FROM backup_devices WHERE token_hash=? AND admin_user_id=?",
                (rs, row) -> new Device(rs.getString(1), rs.getBoolean(2)), sha(token), adminId(auth));
        return found.isEmpty() ? null : found.getFirst();
    }

    Device require(Authentication auth, HttpServletRequest request) {
        Device device = existing(auth, request);
        if (device == null) throw new ResponseStatusException(HttpStatus.PRECONDITION_REQUIRED, "Register this device first");
        jdbc.update("UPDATE backup_devices SET last_seen_at=CURRENT_TIMESTAMP(6) WHERE id=?", device.id());
        return device;
    }

    Device preference(Device device, boolean enabled) {
        jdbc.update("UPDATE backup_devices SET auto_download=? WHERE id=?", enabled, device.id());
        return new Device(device.id(), enabled);
    }

    List<BackupCatalog.Entry> pending(Device device) {
        Set<String> done = jdbc.query("SELECT backup_name FROM backup_downloads WHERE device_id=? AND status='COMPLETED'",
                (rs, row) -> rs.getString(1), device.id()).stream().collect(Collectors.toSet());
        return catalog.list().stream().filter(entry -> !done.contains(entry.name())).toList();
    }

    Claim claim(Device device, String name) {
        if (!BackupService.isBackupName(name)) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        Integer completed = jdbc.queryForObject("SELECT COUNT(*) FROM backup_downloads WHERE device_id=? AND backup_name=? AND status='COMPLETED'",
                Integer.class, device.id(), name);
        if (completed != null && completed > 0) throw new ResponseStatusException(HttpStatus.CONFLICT, "Already downloaded");
        BackupCatalog.Entry entry = catalog.find(name);
        String digest = catalog.checksum(entry);
        String token = UUID.randomUUID().toString();
        try {
            jdbc.update("INSERT INTO backup_downloads(device_id,backup_name,claim_token,status,size_bytes,sha256) VALUES(?,?,?,'IN_PROGRESS',?,?)",
                    device.id(), name, token, entry.sizeBytes(), digest);
            return new Claim(token, entry.sizeBytes(), digest);
        } catch (DuplicateKeyException duplicate) {
            int renewed = jdbc.update("UPDATE backup_downloads SET claim_token=?,claimed_at=CURRENT_TIMESTAMP(6),download_started_at=NULL,served_at=NULL,size_bytes=?,sha256=? "
                            + "WHERE device_id=? AND backup_name=? AND status='IN_PROGRESS' "
                            + "AND served_at IS NULL AND claimed_at < ?",
                    token, entry.sizeBytes(), digest, device.id(), name,
                    java.sql.Timestamp.from(java.time.Instant.now().minus(java.time.Duration.ofHours(24))));
            if (renewed == 1) return new Claim(token, entry.sizeBytes(), digest);
            var existing = jdbc.query("SELECT claim_token,size_bytes,sha256 FROM backup_downloads "
                            + "WHERE device_id=? AND backup_name=? AND status='IN_PROGRESS'",
                    (rs, row) -> new Claim(rs.getString(1), rs.getLong(2), rs.getString(3)), device.id(), name);
            if (!existing.isEmpty()) return existing.getFirst();
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Already downloaded or in progress");
        }
    }

    void requireClaim(Device device, String name, String token) {
        if (token == null || !token.matches("[0-9a-f-]{36}")) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM backup_downloads WHERE device_id=? AND backup_name=? AND claim_token=? AND status='IN_PROGRESS'",
                Integer.class, device.id(), name, token);
        if (count == null || count != 1) throw new ResponseStatusException(HttpStatus.CONFLICT, "Download claim unavailable");
    }

    void served(Device device, String name, String token) {
        jdbc.update("UPDATE backup_downloads SET served_at=CURRENT_TIMESTAMP(6) WHERE device_id=? AND backup_name=? AND claim_token=? AND status='IN_PROGRESS' AND download_started_at IS NOT NULL",
                device.id(), name, token);
    }

    void startStream(Device device, String name, String token) {
        int changed = jdbc.update("UPDATE backup_downloads SET download_started_at=CURRENT_TIMESTAMP(6) WHERE device_id=? AND backup_name=? AND claim_token=? AND status='IN_PROGRESS' AND download_started_at IS NULL AND served_at IS NULL",
                device.id(), name, token);
        if (changed != 1) throw new ResponseStatusException(HttpStatus.CONFLICT, "Download already started");
    }

    void abortStream(Device device, String name, String token) {
        jdbc.update("UPDATE backup_downloads SET download_started_at=NULL WHERE device_id=? AND backup_name=? AND claim_token=? AND status='IN_PROGRESS' AND served_at IS NULL",
                device.id(), name, token);
    }

    void complete(Device device, String name, String token, long size, String digest) {
        if (digest == null || !digest.matches("[0-9a-f]{64}")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        int changed = jdbc.update("UPDATE backup_downloads SET status='COMPLETED',completed_at=CURRENT_TIMESTAMP(6) "
                        + "WHERE device_id=? AND backup_name=? AND claim_token=? AND status='IN_PROGRESS' "
                        + "AND served_at IS NOT NULL AND size_bytes=? AND sha256=?",
                device.id(), name, token, size, digest);
        if (changed != 1) {
            Integer done = jdbc.queryForObject("SELECT COUNT(*) FROM backup_downloads WHERE device_id=? AND backup_name=? "
                            + "AND claim_token=? AND status='COMPLETED' AND size_bytes=? AND sha256=?",
                    Integer.class, device.id(), name, token, size, digest);
            if (done == null || done != 1)
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Download verification incomplete");
        }
    }

    ClaimState claimState(Device device, String name, String token) {
        if (token == null || !token.matches("[0-9a-f-]{36}")) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        var rows = jdbc.query("SELECT status,served_at FROM backup_downloads WHERE device_id=? AND backup_name=? AND claim_token=?",
                (rs, row) -> new ClaimState(rs.getString(1), rs.getTimestamp(2) != null), device.id(), name, token);
        return rows.isEmpty() ? new ClaimState("MISSING", false) : rows.getFirst();
    }

    void release(Device device, String name, String token) {
        if (token == null || !token.matches("[0-9a-f-]{36}")) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        int deleted = jdbc.update("DELETE FROM backup_downloads WHERE device_id=? AND backup_name=? AND claim_token=? AND status='IN_PROGRESS'",
                device.id(), name, token);
        if (deleted == 0) {
            Integer other = jdbc.queryForObject("SELECT COUNT(*) FROM backup_downloads WHERE device_id=? AND backup_name=? AND claim_token<>?",
                    Integer.class, device.id(), name, token);
            if (other != null && other > 0) throw new ResponseStatusException(HttpStatus.CONFLICT, "Download claim unavailable");
        }
    }
}
