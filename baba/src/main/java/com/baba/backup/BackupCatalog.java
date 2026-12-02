package com.baba.backup;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.security.MessageDigest;
import java.util.HexFormat;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name = "app.backup.enabled", havingValue = "true")
public final class BackupCatalog {
    public record Entry(String name, long sizeBytes, String sha256, boolean localAvailable) {}
    private static final Logger log = LoggerFactory.getLogger(BackupCatalog.class);
    private final BackupSettings settings;
    private final BackupStore store;

    BackupCatalog(BackupSettings settings, BackupStore store) {
        this.settings = settings;
        this.store = store;
    }

    List<Entry> list() {
        return store.listKeys().stream()
                .filter(key -> key.startsWith(BackupService.PREFIX))
                .map(key -> key.substring(BackupService.PREFIX.length()))
                .filter(BackupService::isBackupName)
                .sorted(Comparator.reverseOrder())
                .map(this::findOrNull)
                .filter(Objects::nonNull)
                .toList();
    }

    Entry find(String name) {
        if (!BackupService.isBackupName(name)) throw new IllegalArgumentException("Invalid backup name");
        String key = BackupService.PREFIX + name;

        BackupStore.VerifiedObject verified = store.describe(key);
        Path local = settings.directory().resolve(name);
        boolean exists = false;
        try {
            exists = Files.isRegularFile(local, LinkOption.NOFOLLOW_LINKS)
                    && Files.size(local) == verified.sizeBytes();
        } catch (java.io.IOException ignored) {  }
        return new Entry(name, verified.sizeBytes(), verified.sha256(), exists);
    }

    private Entry findOrNull(String name) {
        try {
            return find(name);
        } catch (RuntimeException error) {
            log.warn("Skipping unavailable backup {}: {}", name, error.getClass().getSimpleName());
            return null;
        }
    }

    java.io.InputStream open(String name) { return store.open(BackupService.PREFIX + name); }

    String checksum(Entry entry) {
        if (entry.sha256() != null) return entry.sha256();
        try (var input = open(entry.name())) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[1024 * 1024];
            for (int n; (n = input.read(buffer)) != -1;) digest.update(buffer, 0, n);
            return HexFormat.of().formatHex(digest.digest());
        } catch (Exception error) { throw new IllegalStateException("Backup checksum unavailable", error); }
    }
}
