package com.baba.backup;

import static org.junit.jupiter.api.Assertions.*;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.Test;

class BackupCryptoTest {
    private static final String KEY = Base64.getEncoder().encodeToString(new byte[32]);

    @Test void encryptedGzipRoundTripAndTamperingFails() throws Exception {
        var crypto = new BackupCrypto(KEY);
        var encrypted = new ByteArrayOutputStream();
        try (var gzip = new GZIPOutputStream(crypto.encrypt(encrypted))) {
            gzip.write("CREATE TABLE demo (id INT);\n".getBytes(StandardCharsets.UTF_8));
        }
        byte[] content = encrypted.toByteArray();
        assertFalse(new String(content, StandardCharsets.ISO_8859_1).contains("CREATE TABLE"));
        try (var gzip = new GZIPInputStream(crypto.decrypt(new ByteArrayInputStream(content)))) {
            assertEquals("CREATE TABLE demo (id INT);\n", new String(gzip.readAllBytes(), StandardCharsets.UTF_8));
        }
        byte[] changed = Arrays.copyOf(content, content.length);
        changed[changed.length - 1] ^= 1;
        assertThrows(IOException.class, () -> {
            try (var input = crypto.decrypt(new ByteArrayInputStream(changed))) { input.readAllBytes(); }
        });
        assertThrows(IOException.class, () -> {
            try (var gzip = new GZIPInputStream(crypto.decrypt(new ByteArrayInputStream(changed)))) {
                gzip.readAllBytes();
            }
        });
    }

    @Test void largeFilesUseBoundedFramesAndRequireFinalFrame() throws Exception {
        var crypto = new BackupCrypto(KEY);
        byte[] original = new byte[200_000];
        new java.util.Random(42).nextBytes(original);
        var output = new ByteArrayOutputStream();
        try (var encrypted = crypto.encrypt(output)) { encrypted.write(original); }
        byte[] content = output.toByteArray();
        try (var decrypted = crypto.decrypt(new ByteArrayInputStream(content))) {
            assertArrayEquals(original, decrypted.readAllBytes());
        }
        byte[] truncated = Arrays.copyOf(content, content.length - 20);
        assertThrows(IOException.class, () -> {
            try (var decrypted = crypto.decrypt(new ByteArrayInputStream(truncated))) {
                decrypted.readAllBytes();
            }
        });
    }

    @Test void invalidKeyIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> new BackupCrypto(""));
    }
}
