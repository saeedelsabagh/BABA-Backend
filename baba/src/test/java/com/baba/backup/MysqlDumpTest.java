package com.baba.backup;

import static org.junit.jupiter.api.Assertions.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.zip.GZIPInputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MysqlDumpTest {
    @TempDir Path temp;

    private BackupSettings settings(String script) throws IOException {
        boolean windows = System.getProperty("os.name").toLowerCase().contains("win");
        Path executable = temp.resolve(windows ? "fake-dump.cmd" : "fake-dump.sh");
        Files.writeString(executable, windows ? "@echo off\r\n" + script : "#!/bin/sh\n" + script);
        executable.toFile().setExecutable(true);
        return new BackupSettings(temp, executable, "jdbc:mysql://localhost:3306/baba",
                "tester", "test-password", "https://r2.example.test", "access", "secret", "baba", "auto", 7,
                Duration.ofSeconds(5));
    }

    @Test void processOutputIsCompressedAndValidated() throws Exception {
        boolean windows = System.getProperty("os.name").toLowerCase().contains("win");
        var settings = settings(windows ? "echo CREATE TABLE demo (id INT);\r\n" : "printf 'CREATE TABLE demo (id INT);\\n'\n");
        Path output = temp.resolve("good.sql.gz");
        new MysqlDump(settings).create(output);
        try (GZIPInputStream input = new GZIPInputStream(Files.newInputStream(output))) {
            assertTrue(new String(input.readAllBytes(), StandardCharsets.UTF_8).contains("CREATE TABLE demo"));
        }
        assertEquals(0, Files.list(temp).filter(p -> p.getFileName().toString().endsWith(".cnf")).count());
    }

    @Test void emptySqlFailsValidation() throws Exception {
        boolean windows = System.getProperty("os.name").toLowerCase().contains("win");
        var settings = settings(windows ? "exit /b 0\r\n" : "exit 0\n");
        assertThrows(IOException.class, () -> new MysqlDump(settings).create(temp.resolve("empty.sql.gz")));
    }

    @Test void encryptedDumpContainsNoReadableSqlAndRestoresThroughKey() throws Exception {
        boolean windows = System.getProperty("os.name").toLowerCase().contains("win");
        var settings = settings(windows ? "echo CREATE TABLE demo (id INT);\r\n"
                : "printf 'CREATE TABLE demo (id INT);\\n'\n");
        var crypto = new BackupCrypto(java.util.Base64.getEncoder().encodeToString(new byte[32]));
        Path output = temp.resolve("good.sql.gz.enc");
        new MysqlDump(settings, 0, crypto).create(output);
        assertFalse(new String(Files.readAllBytes(output), StandardCharsets.ISO_8859_1).contains("CREATE TABLE"));
        try (var gzip = new GZIPInputStream(crypto.decrypt(Files.newInputStream(output)))) {
            assertTrue(new String(gzip.readAllBytes(), StandardCharsets.UTF_8).contains("CREATE TABLE demo"));
        }
    }

    @Test void nonzeroExitFailsEvenWithSqlOutput() throws Exception {
        boolean windows = System.getProperty("os.name").toLowerCase().contains("win");
        var settings = settings(windows ? "echo SELECT 1;\r\nexit /b 2\r\n" : "printf 'SELECT 1;\\n'\nexit 2\n");
        assertThrows(IOException.class, () -> new MysqlDump(settings).create(temp.resolve("failed.sql.gz")));
    }
}
