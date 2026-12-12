package com.baba.backup;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.io.UncheckedIOException;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.ContentStreamProvider;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.AbortMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.CompleteMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.CompletedMultipartUpload;
import software.amazon.awssdk.services.s3.model.CompletedPart;
import software.amazon.awssdk.services.s3.model.CreateMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.model.S3Object;
import software.amazon.awssdk.services.s3.model.UploadPartRequest;

interface BackupStore {
    record VerifiedObject(long sizeBytes, String sha256) {}
    record OrphanInspection(long sizeBytes, String sha256) {}
    void uploadAndVerify(String key, Path file, long size, String sha256);
    List<String> listKeys();
    void delete(String key);
    default boolean recover(String key, Path file, long size, String sha256) { return false; }
    default List<String> unverifiedKeys() { return List.of(); }
    default OrphanInspection inspectOrphan(String key) { throw new UnsupportedOperationException(); }
    default VerifiedObject describe(String key) { throw new UnsupportedOperationException(); }
    default InputStream open(String key) { throw new UnsupportedOperationException(); }
}

final class R2BackupStore implements BackupStore {
    static final String VERIFIED_PREFIX = "backups/verified/";
    private static final Logger log = LoggerFactory.getLogger(R2BackupStore.class);
    private static final long MIB = 1024L * 1024;
    private static final long MAX_OBJECT_SIZE = 5L * 1024 * 1024 * 1024 * 1024;
    private final S3Client s3;
    private final String bucket;
    private final Path localDirectory;
    private final long minimumPartSize;
    private final BackupCrypto crypto;
    private final Map<String, String> verifiedEtags = new ConcurrentHashMap<>();

    R2BackupStore(S3Client s3, String bucket, Path localDirectory) {
        this(s3, bucket, localDirectory, 64 * MIB);
    }

    R2BackupStore(S3Client s3, String bucket, Path localDirectory, BackupCrypto crypto) {
        this(s3, bucket, localDirectory, 64 * MIB, crypto);
    }

    private static String contentType(String key) {
        return key.endsWith(BackupCrypto.SUFFIX) ? "application/octet-stream" : "application/gzip";
    }

    private InputStream plaintext(InputStream input, String name) throws IOException {
        if (!name.endsWith(BackupCrypto.SUFFIX)) return input;
        if (crypto == null) throw new IOException("Encrypted backup key is unavailable");
        return crypto.decrypt(input);
    }

    R2BackupStore(S3Client s3, String bucket, Path localDirectory, long minimumPartSize) {
        this(s3, bucket, localDirectory, minimumPartSize, null);
    }

    R2BackupStore(S3Client s3, String bucket, Path localDirectory, long minimumPartSize, BackupCrypto crypto) {
        if (minimumPartSize < 5 * MIB || minimumPartSize > 5L * 1024 * MIB)
            throw new IllegalArgumentException("Invalid multipart part size");
        this.s3 = s3;
        this.bucket = bucket;
        this.localDirectory = localDirectory;
        this.minimumPartSize = minimumPartSize;
        this.crypto = crypto;
    }

    @Override public void uploadAndVerify(String key, Path file, long size, String sha256) {
        if (size <= 0 || size > MAX_OBJECT_SIZE) throw new IllegalArgumentException("Unsupported backup size");
        if (sha256 == null || !sha256.matches("[0-9a-f]{64}")) throw new IllegalArgumentException("Invalid backup checksum");
        if (size > minimumPartSize) multipartUpload(key, file, size);
        else s3.putObject(PutObjectRequest.builder().bucket(bucket).key(key)
                .contentType(contentType(key)).build(), RequestBody.fromFile(file));
        verifyContent(key, size, sha256);

        markVerified(key, size, sha256);
    }

    private void multipartUpload(String key, Path file, long size) {
        String uploadId = s3.createMultipartUpload(CreateMultipartUploadRequest.builder()
                .bucket(bucket).key(key).contentType(contentType(key)).build()).uploadId();
        boolean completed = false;
        try {
            long partSize = partSizeFor(size);
            List<CompletedPart> parts = new ArrayList<>();
            for (long offset = 0; offset < size; offset += partSize) {
                int number = parts.size() + 1;
                long length = Math.min(partSize, size - offset);
                long position = offset;
                ContentStreamProvider provider = () -> segment(file, position, length);
                var response = s3.uploadPart(UploadPartRequest.builder().bucket(bucket).key(key)
                        .uploadId(uploadId).partNumber(number).contentLength(length).build(),
                        RequestBody.fromContentProvider(provider, length, "application/octet-stream"));
                parts.add(CompletedPart.builder().partNumber(number).eTag(response.eTag()).build());
            }
            s3.completeMultipartUpload(CompleteMultipartUploadRequest.builder().bucket(bucket).key(key)
                    .uploadId(uploadId).multipartUpload(CompletedMultipartUpload.builder().parts(parts).build()).build());
            completed = true;
        } finally {
            if (!completed) {
                try { s3.abortMultipartUpload(AbortMultipartUploadRequest.builder()
                        .bucket(bucket).key(key).uploadId(uploadId).build()); }
                catch (Exception ignored) {  }
            }
        }
    }

    long partSizeFor(long size) {
        long needed = (size + 9999) / 10000;
        long rounded = ((needed + MIB - 1) / MIB) * MIB;
        return Math.max(minimumPartSize, rounded);
    }

    private static InputStream segment(Path file, long offset, long length) {
        try {
            FileChannel channel = FileChannel.open(file, StandardOpenOption.READ);
            channel.position(offset);
            return new FilterInputStream(Channels.newInputStream(channel)) {
                private long remaining = length;
                @Override public int read() throws IOException {
                    if (remaining == 0) return -1;
                    int value = super.read();
                    if (value >= 0) remaining--;
                    return value;
                }
                @Override public int read(byte[] bytes, int start, int count) throws IOException {
                    if (remaining == 0) return -1;
                    int read = super.read(bytes, start, (int) Math.min(count, remaining));
                    if (read > 0) remaining -= read;
                    return read;
                }
            };
        } catch (IOException error) { throw new UncheckedIOException(error); }
    }

    private void verifyObject(String key, long size) {
        long remote = s3.headObject(HeadObjectRequest.builder().bucket(bucket).key(key).build()).contentLength();
        if (remote != size) throw new IllegalStateException("Uploaded backup size verification failed");
    }

    private void verifyContent(String key, long size, String sha256) {
        verifyObject(key, size);
        try (InputStream remote = s3.getObject(GetObjectRequest.builder().bucket(bucket).key(key).build())) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[1024 * 1024];
            long read = 0;
            for (int n; (n = remote.read(buffer)) != -1;) { digest.update(buffer, 0, n); read += n; }
            if (read != size || !HexFormat.of().formatHex(digest.digest()).equals(sha256))
                throw new IllegalStateException("Cloud backup checksum verification failed");
        } catch (IOException | NoSuchAlgorithmException error) {
            throw new IllegalStateException("Cloud backup checksum verification failed", error);
        }
    }

    private void verifyMarkedObject(String key, long size, String sha256, String markerEtag) {
        var head = s3.headObject(HeadObjectRequest.builder().bucket(bucket).key(key).build());
        if (head.contentLength() != size) throw new IllegalStateException("Cloud backup size verification failed");
        String etag = normalizeEtag(head.eTag());
        if (etag != null && etag.equals(markerEtag)) return;
        String fingerprint = etag == null ? null : etag + ":" + size + ":" + sha256;
        if (fingerprint == null || !fingerprint.equals(verifiedEtags.get(key))) {
            verifyContent(key, size, sha256);
            if (fingerprint != null) verifiedEtags.put(key, fingerprint);
        }
        if (etag != null) {
            try { markVerified(key, size, sha256); }
            catch (RuntimeException error) {
                log.warn("Could not refresh verification marker for {}: {}", key, error.getClass().getSimpleName());
            }
        }
    }

    private static String normalizeEtag(String etag) {
        if (etag == null) return null;
        String value = etag.replace("\"", "").strip();
        return value.matches("[0-9a-zA-Z-]{1,128}") ? value : null;
    }

    @Override public boolean recover(String key, Path file, long size, String sha256) {
        try { verifyContent(key, size, sha256); }
        catch (S3Exception error) {
            if (error.statusCode() == 404) return false;
            throw error;
        }
        markVerified(key, size, sha256);
        return true;
    }

    @Override public List<String> unverifiedKeys() {
        Set<String> verified = new HashSet<>(listKeys());
        return list(BackupService.PREFIX).stream().map(S3Object::key)
                .filter(key -> key.startsWith(BackupService.PREFIX))
                .filter(key -> BackupService.isBackupName(key.substring(BackupService.PREFIX.length())))
                .filter(key -> !verified.contains(key)).toList();
    }

    @Override public OrphanInspection inspectOrphan(String key) {
        if (!key.startsWith(BackupService.PREFIX)
                || !BackupService.isBackupName(key.substring(BackupService.PREFIX.length())))
            throw new IllegalArgumentException("Invalid backup key");
        long expected = s3.headObject(HeadObjectRequest.builder().bucket(bucket).key(key).build()).contentLength();
        if (expected <= 0) throw new IllegalStateException("Empty orphan backup");
        try (InputStream remote = s3.getObject(GetObjectRequest.builder().bucket(bucket).key(key).build())) {
            var digest = MessageDigest.getInstance("SHA-256");
            class CountingInput extends FilterInputStream {
                long count;
                CountingInput(InputStream input) { super(input); }
                @Override public int read() throws IOException {
                    int value = super.read();
                    if (value >= 0) count++;
                    return value;
                }
                @Override public int read(byte[] bytes, int offset, int length) throws IOException {
                    int n = super.read(bytes, offset, length);
                    if (n > 0) count += n;
                    return n;
                }
            }
            var counted = new CountingInput(remote);
            try (var gzip = new java.util.zip.GZIPInputStream(
                    plaintext(new java.security.DigestInputStream(counted, digest), key))) {
                byte[] buffer = new byte[1024 * 1024];
                long sqlBytes = 0;
                for (int n; (n = gzip.read(buffer)) != -1;) sqlBytes += n;
                if (sqlBytes <= 0 || counted.count != expected)
                    throw new IllegalStateException("Orphan backup is incomplete");
            }
            return new OrphanInspection(expected, HexFormat.of().formatHex(digest.digest()));
        } catch (IOException | NoSuchAlgorithmException error) {
            throw new IllegalStateException("Orphan backup inspection failed", error);
        }
    }

    private static String checksum(Path file) {
        try (InputStream input = Files.newInputStream(file)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[1024 * 1024];
            for (int n; (n = input.read(buffer)) != -1;) digest.update(buffer, 0, n);
            return HexFormat.of().formatHex(digest.digest());
        } catch (IOException | NoSuchAlgorithmException error) { throw new IllegalStateException("Backup checksum failed", error); }
    }

    private void markVerified(String key, long size, String sha256) {
        String marker = markerKey(key);
        String etag = normalizeEtag(s3.headObject(HeadObjectRequest.builder().bucket(bucket).key(key).build()).eTag());
        Map<String, String> markerMetadata = new HashMap<>();
        markerMetadata.put("size", Long.toString(size));
        markerMetadata.put("sha256", sha256);
        if (etag != null) markerMetadata.put("etag", etag);
        s3.putObject(PutObjectRequest.builder().bucket(bucket).key(marker)
                .metadata(markerMetadata).build(), RequestBody.fromString("verified"));
        Map<String, String> metadata = s3.headObject(HeadObjectRequest.builder().bucket(bucket).key(marker)
                .build()).metadata();
        if (!Long.toString(size).equals(metadata.get("size")) || !sha256.equals(metadata.get("sha256")))
            throw new IllegalStateException("Backup verification marker failed");
    }

    private static String markerKey(String key) {
        return VERIFIED_PREFIX + key.substring(BackupService.PREFIX.length()) + ".ok";
    }

    @Override public List<String> listKeys() {
        List<String> verified = new ArrayList<>();
        Set<String> marked = new HashSet<>();
        for (S3Object object : list(VERIFIED_PREFIX)) {
            String marker = object.key();
            if (!marker.startsWith(VERIFIED_PREFIX) || !marker.endsWith(".ok")) continue;
            String name = marker.substring(VERIFIED_PREFIX.length(), marker.length() - 3);
            if (!BackupService.isBackupName(name)) continue;
            String key = BackupService.PREFIX + name;
            try {
                Map<String, String> metadata = s3.headObject(HeadObjectRequest.builder().bucket(bucket).key(marker)
                        .build()).metadata();
                String value = metadata.get("size");
                long expected = Long.parseLong(value);
                if (expected <= 0 || !String.valueOf(metadata.get("sha256")).matches("[0-9a-f]{64}"))
                    throw new IllegalStateException("Invalid backup marker");
                verifyMarkedObject(key, expected, metadata.get("sha256"), metadata.get("etag"));
                marked.add(key);
                verified.add(key);
            } catch (S3Exception error) {
                if (error.statusCode() != 404) throw error;
            } catch (RuntimeException error) {
                log.warn("Skipping invalid backup marker {}: {}", name, error.getClass().getSimpleName());
            }
        }

        if (localDirectory != null) {
            for (S3Object object : list(BackupService.PREFIX)) {
                String key = object.key();
                if (!key.startsWith(BackupService.PREFIX) || marked.contains(key)) continue;
                String name = key.substring(BackupService.PREFIX.length());
                if (!BackupService.isBackupName(name)) continue;
                Path local = localDirectory.resolve(name);
                try {
                    if (Files.isRegularFile(local, LinkOption.NOFOLLOW_LINKS) && Files.size(local) == object.size()
                            && validBackup(local)) {
                        String digest = checksum(local);
                        verifyContent(key, object.size(), digest);
                        markVerified(key, object.size(), digest);
                        verified.add(key);
                    }
                } catch (IOException | RuntimeException error) {
                    log.warn("Skipping unverified cloud backup {}: {}", name, error.getClass().getSimpleName());
                }
            }
        }
        return verified;
    }

    private boolean validBackup(Path file) throws IOException {
        try (var input = Files.newInputStream(file);
             var gzip = new java.util.zip.GZIPInputStream(plaintext(input, file.getFileName().toString()))) {
            byte[] buffer = new byte[1024 * 1024];
            long bytes = 0;
            for (int n; (n = gzip.read(buffer)) != -1;) bytes += n;
            return bytes > 0;
        } catch (IOException error) { return false; }
    }

    private List<S3Object> list(String prefix) {
        List<S3Object> objects = new ArrayList<>();
        String token = null;
        do {
            var page = s3.listObjectsV2(ListObjectsV2Request.builder().bucket(bucket)
                    .prefix(prefix).continuationToken(token).build());
            objects.addAll(page.contents());
            token = Boolean.TRUE.equals(page.isTruncated()) ? page.nextContinuationToken() : null;
        } while (token != null);
        return objects;
    }

    @Override public void delete(String key) {
        s3.deleteObject(DeleteObjectRequest.builder().bucket(bucket).key(key).build());
        s3.deleteObject(DeleteObjectRequest.builder().bucket(bucket).key(markerKey(key)).build());
        verifiedEtags.remove(key);
    }

    @Override public VerifiedObject describe(String key) {
        if (!key.startsWith(BackupService.PREFIX)
                || !BackupService.isBackupName(key.substring(BackupService.PREFIX.length())))
            throw new IllegalArgumentException("Invalid backup key");
        Map<String, String> metadata = s3.headObject(HeadObjectRequest.builder().bucket(bucket)
                .key(markerKey(key)).build()).metadata();
        long size = Long.parseLong(metadata.get("size"));
        if (size <= 0) throw new IllegalStateException("Invalid backup size");
        verifyObject(key, size);
        String sha = metadata.get("sha256");
        if (sha != null && !sha.matches("[0-9a-f]{64}")) throw new IllegalStateException("Invalid backup checksum");
        return new VerifiedObject(size, sha);
    }

    @Override public InputStream open(String key) {
        describe(key);
        return s3.getObject(GetObjectRequest.builder().bucket(bucket).key(key).build());
    }
}
