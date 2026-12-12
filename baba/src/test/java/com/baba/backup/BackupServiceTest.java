package com.baba.backup;

import static org.junit.jupiter.api.Assertions.*;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BackupServiceTest {
    @TempDir Path temp;

    private BackupSettings settings(int retention) throws IOException {
        Path executable = Files.createFile(temp.resolve("mysqldump-fake"));
        executable.toFile().setExecutable(true);
        return new BackupSettings(temp.resolve("backups"), executable,
                "jdbc:mysql://localhost:3306/baba", "test", "test", "https://r2.example.test",
                "access", "secret", "baba", "auto", retention, Duration.ofSeconds(5));
    }

    private static BackupResult dump(Path output) throws Exception {
        try (GZIPOutputStream gzip = new GZIPOutputStream(Files.newOutputStream(output))) {
            gzip.write("CREATE TABLE sample (id INT);\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        String sha256 = java.util.HexFormat.of().formatHex(
                java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(output)));
        return new BackupResult(output, Files.size(output), sha256, Duration.ZERO);
    }

    private static BackupResult encryptedDump(Path output, BackupCrypto crypto) throws Exception {
        try (GZIPOutputStream gzip = new GZIPOutputStream(crypto.encrypt(Files.newOutputStream(output)))) {
            gzip.write("CREATE TABLE sample (id INT);\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        String sha256 = java.util.HexFormat.of().formatHex(
                java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(output)));
        return new BackupResult(output, Files.size(output), sha256, Duration.ZERO);
    }

    private static String name(int day) {
        return "baba-202601" + String.format("%02d", day) + "T030000Z-00000000000000000000000000000000.sql.gz";
    }

    private static final class FakeStore implements BackupStore {
        final List<String> keys = new ArrayList<>();
        final List<String> deleted = new ArrayList<>();
        boolean failUpload;
        boolean failList;
        long newestSize;
        boolean recoverPending;
        final java.util.concurrent.atomic.AtomicInteger uploadCalls = new java.util.concurrent.atomic.AtomicInteger();
        @Override public void uploadAndVerify(String key, Path file, long size, String sha256) {
            uploadCalls.incrementAndGet();
            if (failUpload) throw new IllegalStateException("R2 unavailable");
            assertTrue(size > 0);
            assertTrue(Files.isRegularFile(file));
            assertTrue(sha256.matches("[0-9a-f]{64}"));
            keys.add(key);
            newestSize = size;
        }
        @Override public List<String> listKeys() {
            if (failList) throw new IllegalStateException("R2 list unavailable");
            return List.copyOf(keys);
        }
        @Override public void delete(String key) { deleted.add(key); keys.remove(key); }
        @Override public VerifiedObject describe(String key) { return new VerifiedObject(newestSize, "0".repeat(64)); }
        @Override public boolean recover(String key, Path file, long size, String sha256) {
            if (!recoverPending) return false;
            keys.add(key);
            return true;
        }
    }

    @Test void successfulBackupCreatesReadableGzipAndRotatesBothStores() throws Exception {
        BackupSettings settings = settings(2);
        Files.createDirectories(settings.directory());
        for (int day = 1; day <= 3; day++) Files.writeString(settings.directory().resolve(name(day)), "old");
        Files.writeString(settings.directory().resolve("somebody-else.sql.gz"), "keep");
        FakeStore store = new FakeStore();
        for (int day = 1; day <= 3; day++) store.keys.add(BackupService.PREFIX + name(day));
        store.keys.add("backups/full/somebody-else.sql.gz");
        BackupService service = new BackupService(settings, BackupServiceTest::dump, store, () -> () -> {});
        var result = service.run();
        assertEquals("SUCCESS", result.status());
        assertEquals(2, Files.list(settings.directory()).filter(Files::isRegularFile)
                .filter(p -> p.getFileName().toString().startsWith("baba-")).count());
        assertTrue(Files.exists(settings.directory().resolve("somebody-else.sql.gz")));
        assertEquals(2, store.keys.stream().filter(k -> k.contains("baba-")).count());
        assertTrue(store.keys.contains("backups/full/somebody-else.sql.gz"));
        assertEquals(2, store.deleted.size());
        try (GZIPInputStream gzip = new GZIPInputStream(Files.newInputStream(Path.of(result.localFile())))) {
            assertTrue(new String(gzip.readAllBytes()).contains("CREATE TABLE"));
        }
    }

    @Test void uploadFailurePreservesOldBackupsAndNewLocalCopy() throws Exception {
        BackupSettings settings = settings(1);
        Files.createDirectories(settings.directory());
        Path old = Files.writeString(settings.directory().resolve(name(1)), "old");
        FakeStore store = new FakeStore(); store.failUpload = true;
        store.keys.add(BackupService.PREFIX + name(1));
        var result = new BackupService(settings, BackupServiceTest::dump, store, () -> () -> {}).run();
        assertEquals("PARTIAL", result.status());
        assertTrue(Files.exists(old));
        assertTrue(Files.isRegularFile(Path.of(result.localFile())));
        assertTrue(store.deleted.isEmpty());
    }

    @Test void creationFailureDoesNotRotate() throws Exception {
        BackupSettings settings = settings(1);
        Files.createDirectories(settings.directory());
        Path old = Files.writeString(settings.directory().resolve(name(1)), "old");
        FakeStore store = new FakeStore();
        var result = new BackupService(settings, path -> { throw new IOException("failed"); }, store, () -> () -> {}).run();
        assertEquals("FAILED", result.status());
        assertTrue(Files.exists(old));
        assertTrue(store.deleted.isEmpty());
    }

    @Test void localCleanupContinuesWhenCloudCleanupFails() throws Exception {
        BackupSettings settings = settings(1);
        Files.createDirectories(settings.directory());
        Path old = Files.writeString(settings.directory().resolve(name(1)), "old");
        FakeStore store = new FakeStore(); store.failList = true;
        var result = new BackupService(settings, BackupServiceTest::dump, store, () -> () -> {}).run();
        assertEquals("SUCCESS", result.status());
        assertFalse(Files.exists(old));
        assertTrue(result.error().contains("Cloud retention error"));
    }

    @Test void retentionNeverDeletesTheJustVerifiedBackup() throws Exception {
        BackupSettings settings = settings(1);
        Files.createDirectories(settings.directory());
        String future = "baba-20990101T030000Z-00000000000000000000000000000000.sql.gz";
        Files.writeString(settings.directory().resolve(future), "old");
        FakeStore store = new FakeStore(); store.keys.add(BackupService.PREFIX + future);
        var result = new BackupService(settings, BackupServiceTest::dump, store, () -> () -> {}).run();
        assertEquals("SUCCESS", result.status());
        assertTrue(Files.exists(Path.of(result.localFile())));
        assertFalse(Files.exists(settings.directory().resolve(future)));
        assertTrue(store.keys.contains(result.cloudKey()));
        assertFalse(store.keys.contains(BackupService.PREFIX + future));
    }

    @Test void concurrentRunReturnsBusy() throws Exception {
        BackupSettings settings = settings(7);
        CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        BackupService service = new BackupService(settings, path -> {
            entered.countDown();
            assertTrue(release.await(5, TimeUnit.SECONDS));
            return dump(path);
        }, new FakeStore(), () -> () -> {});
        Thread first = new Thread(service::run);
        first.start();
        assertTrue(entered.await(5, TimeUnit.SECONDS));
        assertEquals("RUNNING", service.latest().status());
        assertEquals("BUSY", service.run().status());
        release.countDown(); first.join();
        assertEquals("SUCCESS", service.latest().status());
    }

    @Test void verifiedPendingBackupIsRecoveredBeforeNewBackup() throws Exception {
        BackupSettings settings = settings(7);
        Path pending = settings.directory().resolve("pending");
        Files.createDirectories(pending);
        Path old = pending.resolve(name(1));
        dump(old);
        FakeStore store = new FakeStore();
        store.recoverPending = true;
        var result = new BackupService(settings, BackupServiceTest::dump, store, () -> () -> {}).run();
        assertEquals("SUCCESS", result.status());
        assertFalse(Files.exists(old));
        assertTrue(Files.exists(settings.directory().resolve(name(1))));
        assertTrue(store.keys.contains(BackupService.PREFIX + name(1)));
    }

    @Test void unresolvedOldPendingBackupIsNeverDeleted() throws Exception {
        BackupSettings settings = settings(7);
        Path pending = settings.directory().resolve("pending");
        Files.createDirectories(pending);
        Path old = pending.resolve(name(1));
        dump(old);
        Files.setLastModifiedTime(old, java.nio.file.attribute.FileTime.from(
                java.time.Instant.now().minus(java.time.Duration.ofDays(10))));
        FakeStore store = new FakeStore();
        store.failUpload = true;
        assertEquals("PARTIAL", new BackupService(settings, BackupServiceTest::dump, store, () -> () -> {}).run().status());
        assertTrue(Files.exists(old));
    }

    @Test void startupRecoversVerifiedPendingBackupWithoutCreatingAnotherDump() throws Exception {
        BackupSettings settings = settings(7);
        Path pending = settings.directory().resolve("pending");
        Files.createDirectories(pending);
        Path old = pending.resolve(name(1));
        dump(old);
        FakeStore store = new FakeStore();
        store.recoverPending = true;
        try (BackupService service = new BackupService(settings, path -> {
            fail("Recovery must not start a new database dump");
            return null;
        }, store, () -> () -> {})) {
            service.recoverOnStartup();
            Path completed = settings.directory().resolve(name(1));
            for (int i = 0; i < 100 && !Files.exists(completed); i++) Thread.sleep(20);
            assertTrue(Files.exists(completed));
            assertFalse(Files.exists(old));
        }
    }

    @Test void manualRetryWithSameKeyReturnsExistingBackup() throws Exception {
        BackupSettings settings = settings(7);
        FakeStore store = new FakeStore();
        var dumps = new java.util.concurrent.atomic.AtomicInteger();
        try (BackupService service = new BackupService(settings, path -> {
            dumps.incrementAndGet();
            return dump(path);
        }, store, () -> () -> {})) {
            assertEquals("RUNNING", service.start("admin:fixed-request-key").status());
            for (int i = 0; i < 100 && (service.latest() == null || !"SUCCESS".equals(service.latest().status())); i++)
                Thread.sleep(20);
            assertEquals("SUCCESS", service.latest().status());
            assertEquals("SUCCESS", service.start("admin:fixed-request-key").status());
            assertEquals(1, dumps.get());
        }
        try (BackupService restarted = new BackupService(settings, path -> {
            dumps.incrementAndGet();
            return dump(path);
        }, store, () -> () -> {})) {
            assertEquals("SUCCESS", restarted.start("admin:fixed-request-key").status());
            assertEquals(1, dumps.get());
        }
    }

    @Test void startupCatchesUpOnlyWhenLastBackupIsOlderThan26Hours() throws Exception {
        BackupSettings settings = settings(7);
        Files.createDirectories(settings.directory());
        Files.writeString(settings.directory().resolve(name(1)), "old");
        var dumps = new java.util.concurrent.atomic.AtomicInteger();
        try (BackupService service = new BackupService(settings, path -> {
            dumps.incrementAndGet();
            return dump(path);
        }, new FakeStore(), () -> () -> {}, BackupNotifier.NONE, true)) {
            service.recoverOnStartup();
            for (int i = 0; i < 200 && dumps.get() == 0; i++) Thread.sleep(20);
            assertEquals(1, dumps.get());
            for (int i = 0; i < 200 && (service.latest() == null || !"SUCCESS".equals(service.latest().status())); i++)
                Thread.sleep(20);
            assertEquals("SUCCESS", service.latest().status());
            service.maintenance();
            Thread.sleep(100);
            assertEquals(1, dumps.get());
        }
    }

    @Test void encryptedBackupUsesNewNameAndRecoversPendingWithSameKey() throws Exception {
        BackupSettings settings = settings(7);
        var crypto = new BackupCrypto(java.util.Base64.getEncoder().encodeToString(new byte[32]));
        FakeStore store = new FakeStore();
        try (BackupService service = new BackupService(settings, path -> encryptedDump(path, crypto),
                store, () -> () -> {}, BackupNotifier.NONE, false, crypto)) {
            var result = service.run();
            assertEquals("SUCCESS", result.status());
            assertTrue(result.localFile().endsWith(BackupCrypto.SUFFIX));
            Path completed = Path.of(result.localFile());
            try (var gzip = new GZIPInputStream(crypto.decrypt(Files.newInputStream(completed)))) {
                assertTrue(new String(gzip.readAllBytes()).contains("CREATE TABLE"));
            }
            Path pending = settings.directory().resolve("pending").resolve(completed.getFileName());
            Files.move(completed, pending);
            store.recoverPending = true;
            service.maintenance();
            for (int i = 0; i < 200 && !Files.exists(completed); i++) Thread.sleep(20);
            assertTrue(Files.exists(completed));
            assertFalse(Files.exists(pending));
        }
    }

    @Test void hourlyMaintenanceRetriesPendingUploadWithoutCreatingFreshDump() throws Exception {
        BackupSettings settings = settings(7);
        Path pending = settings.directory().resolve("pending");
        Files.createDirectories(pending);
        String recent = "baba-" + java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'")
                .withZone(java.time.ZoneOffset.UTC).format(java.time.Instant.now())
                + "-00000000000000000000000000000000.sql.gz";
        dump(pending.resolve(recent));
        FakeStore store = new FakeStore();
        store.recoverPending = true;
        try (BackupService service = new BackupService(settings, path -> {
            fail("A recovered recent backup must prevent a second dump");
            return null;
        }, store, () -> () -> {}, BackupNotifier.NONE, true)) {
            service.maintenance();
            for (int i = 0; i < 200 && !Files.exists(settings.directory().resolve(recent)); i++) Thread.sleep(20);
            assertTrue(Files.exists(settings.directory().resolve(recent)));
            assertFalse(Files.exists(pending.resolve(recent)));
        }
    }

    @Test void repeatedR2FailureDoesNotCreateASecondPendingDump() throws Exception {
        BackupSettings settings = settings(7);
        FakeStore store = new FakeStore();
        store.failUpload = true;
        var dumps = new java.util.concurrent.atomic.AtomicInteger();
        try (BackupService service = new BackupService(settings, path -> {
            dumps.incrementAndGet();
            return dump(path);
        }, store, () -> () -> {}, BackupNotifier.NONE, true)) {
            assertEquals("PARTIAL", service.run().status());
            service.maintenance();
            for (int i = 0; i < 200 && store.uploadCalls.get() < 2; i++) Thread.sleep(20);
            assertTrue(store.uploadCalls.get() >= 2);
            assertEquals(1, dumps.get());
        }
    }
}
