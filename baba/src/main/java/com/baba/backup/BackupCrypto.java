package com.baba.backup;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.Objects;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** Bounded-memory, authenticated encryption for new backup files. */
public final class BackupCrypto {
    static final String SUFFIX = ".sql.gz.enc";
    private static final byte[] MAGIC = "BABAENC2".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
    private static final int NONCE_PREFIX_BYTES = 8;
    private static final int TAG_BYTES = 16;
    private static final int CHUNK_BYTES = 64 * 1024;
    private final SecretKeySpec key;

    public BackupCrypto(String base64Key) {
        byte[] bytes;
        try { bytes = Base64.getDecoder().decode(base64Key); }
        catch (RuntimeException error) { throw new IllegalArgumentException("Invalid backup encryption key", error); }
        if (bytes.length != 32) throw new IllegalArgumentException("Backup encryption key must contain 32 bytes");
        key = new SecretKeySpec(bytes, "AES");
        Arrays.fill(bytes, (byte) 0);
    }

    OutputStream encrypt(OutputStream output) throws IOException {
        byte[] prefix = new byte[NONCE_PREFIX_BYTES];
        new SecureRandom().nextBytes(prefix);
        output.write(MAGIC);
        output.write(prefix);
        return new EncryptingOutput(output, prefix);
    }

    InputStream decrypt(InputStream input) throws IOException {
        byte[] header = input.readNBytes(MAGIC.length + NONCE_PREFIX_BYTES);
        if (header.length != MAGIC.length + NONCE_PREFIX_BYTES
                || !Arrays.equals(Arrays.copyOf(header, MAGIC.length), MAGIC))
            throw new IOException("Invalid encrypted backup header");
        return new DecryptingInput(input, Arrays.copyOfRange(header, MAGIC.length, header.length));
    }

    private byte[] frame(int mode, byte[] prefix, long sequence, byte[] data, int length) throws IOException {
        if (sequence > 0xffffffffL) throw new IOException("Encrypted backup is too large");
        byte[] nonce = ByteBuffer.allocate(12).put(prefix).putInt((int) sequence).array();
        byte[] size = ByteBuffer.allocate(4).putInt(length).array();
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(mode, key, new GCMParameterSpec(128, nonce));
            cipher.updateAAD(size);
            return cipher.doFinal(data);
        } catch (GeneralSecurityException error) { throw new IOException("Encrypted backup authentication failed", error); }
    }

    private final class EncryptingOutput extends OutputStream {
        private final OutputStream output;
        private final byte[] prefix;
        private final byte[] buffer = new byte[CHUNK_BYTES];
        private int used;
        private long sequence;
        private boolean closed;

        private EncryptingOutput(OutputStream output, byte[] prefix) { this.output = output; this.prefix = prefix; }

        @Override public void write(int value) throws IOException {
            if (closed) throw new IOException("Encrypted backup output is closed");
            buffer[used++] = (byte) value;
            if (used == buffer.length) writeChunk();
        }

        @Override public void write(byte[] bytes, int offset, int length) throws IOException {
            Objects.checkFromIndexSize(offset, length, bytes.length);
            if (closed) throw new IOException("Encrypted backup output is closed");
            while (length > 0) {
                int count = Math.min(length, buffer.length - used);
                System.arraycopy(bytes, offset, buffer, used, count);
                used += count;
                offset += count;
                length -= count;
                if (used == buffer.length) writeChunk();
            }
        }

        private void writeChunk() throws IOException {
            output.write(ByteBuffer.allocate(4).putInt(used).array());
            output.write(frame(Cipher.ENCRYPT_MODE, prefix, sequence++, Arrays.copyOf(buffer, used), used));
            used = 0;
        }

        @Override public void flush() throws IOException { output.flush(); }

        @Override public void close() throws IOException {
            if (closed) return;
            closed = true;
            try {
                if (used > 0) writeChunk();
                output.write(new byte[4]);
                output.write(frame(Cipher.ENCRYPT_MODE, prefix, sequence, new byte[0], 0));
            } finally { output.close(); }
        }
    }

    private final class DecryptingInput extends InputStream {
        private final InputStream input;
        private final byte[] prefix;
        private byte[] buffer = new byte[0];
        private int offset;
        private long sequence;
        private boolean complete;

        private DecryptingInput(InputStream input, byte[] prefix) { this.input = input; this.prefix = prefix; }

        private boolean load() throws IOException {
            if (complete) return false;
            byte[] size = input.readNBytes(4);
            if (size.length != 4) throw new IOException("Encrypted backup is truncated");
            int length = ByteBuffer.wrap(size).getInt();
            if (length < 0 || length > CHUNK_BYTES) throw new IOException("Invalid encrypted backup frame size");
            byte[] encrypted = input.readNBytes(length + TAG_BYTES);
            if (encrypted.length != length + TAG_BYTES) throw new IOException("Encrypted backup is truncated");
            buffer = frame(Cipher.DECRYPT_MODE, prefix, sequence++, encrypted, length);
            offset = 0;
            if (length == 0) {
                if (input.read() != -1) throw new IOException("Encrypted backup has trailing bytes");
                complete = true;
                return false;
            }
            return true;
        }

        @Override public int read() throws IOException {
            if (offset == buffer.length && !load()) return -1;
            return buffer[offset++] & 0xff;
        }

        @Override public int read(byte[] bytes, int start, int length) throws IOException {
            Objects.checkFromIndexSize(start, length, bytes.length);
            if (length == 0) return 0;
            if (offset == buffer.length && !load()) return -1;
            int count = Math.min(length, buffer.length - offset);
            System.arraycopy(buffer, offset, bytes, start, count);
            offset += count;
            return count;
        }

        @Override public void close() throws IOException {
            try {
                byte[] scratch = new byte[CHUNK_BYTES];
                while (!complete && read(scratch) != -1) { }
            } finally { input.close(); }
        }
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 2 || !"decrypt".equals(args[0]) || !args[1].endsWith(SUFFIX))
            throw new IllegalArgumentException("Usage: BackupCrypto decrypt FILE.sql.gz.enc");
        String key = System.getenv("BABA_BACKUP_AES_KEY");
        if (key == null || key.isBlank()) throw new IllegalStateException("BABA_BACKUP_AES_KEY is missing");
        try (InputStream input = new BackupCrypto(key).decrypt(Files.newInputStream(Path.of(args[1])))) {
            input.transferTo(System.out);
        }
        System.out.flush();
        if (System.out.checkError()) throw new IOException("Could not write decrypted backup");
    }
}
