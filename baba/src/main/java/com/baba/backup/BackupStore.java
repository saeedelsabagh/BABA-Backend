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
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
    void uploadAndVerify(String key, Path file, long size, String sha256);
    List<String> listKeys();
    void delete(String key);
    default int deleteOrphans(Duration minAge) { return 0; }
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

    R2BackupStore(S3Client s3, String bucket, Path localDirectory) {
        this(s3, bucket, localDirectory, 64 * MIB);
    }

    R2BackupStore(S3Client s3, String bucket, Path localDirectory, long minimumPartSize) {
        if (minimumPartSize < 5 * MIB || minimumPartSize > 5L * 1024 * MIB)
            throw new IllegalArgumentException("Invalid multipart part size");
        this.s3 = s3;
        this.bucket = bucket;
        this.localDirectory = localDirectory;
        this.minimumPartSize = minimumPartSize;
    }

    @Override public void uploadAndVerify(String key, Path file, long size, String sha256) {
        if (size <= 0 || size > MAX_OBJECT_SIZE) throw new IllegalArgumentException("Unsupported backup size");
        if (sha256 == null || !sha256.matches("[0-9a-f]{64}")) throw new IllegalArgumentException("Invalid backup checksum");
        if (size > minimumPartSize) multipartUpload(key, file, size);
        else s3.putObject(PutObjectRequest.builder().bucket(bucket).key(key)
                .contentType("application/gzip").build(), RequestBody.fromFile(file));
        verifyObject(key, size);

        markVerified(key, size, sha256);
    }

    private void multipartUpload(String key, Path file, long size) {
        String uploadId = s3.createMultipartUpload(CreateMultipartUploadRequest.builder()
                .bucket(bucket).key(key).contentType("application/gzip").build()).uploadId();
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
        s3.putObject(PutObjectRequest.builder().bucket(bucket).key(marker)
                .metadata(Map.of("size", Long.toString(size), "sha256", sha256)).build(), RequestBody.fromString("verified"));
        Map<String, String> metadata = s3.headObject(HeadObjectRequest.builder().bucket(bucket).key(marker)
                .build()).metadata();
        if (!Long.toString(size).equals(metadata.get("size"))) throw new IllegalStateException("Backup verification marker failed");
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
            marked.add(key);
            try {
                String value = s3.headObject(HeadObjectRequest.builder().bucket(bucket).key(marker)
                        .build()).metadata().get("size");
                long expected = Long.parseLong(value);
                verifyObject(key, expected);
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
                    if (Files.isRegularFile(local, LinkOption.NOFOLLOW_LINKS) && Files.size(local) == object.size()) {
                        verifyObject(key, object.size());
                        markVerified(key, object.size(), checksum(local));
                        verified.add(key);
                    }
                } catch (IOException error) { throw new UncheckedIOException(error); }
            }
        }
        return verified;
    }

    @Override public int deleteOrphans(Duration minAge) {
        Set<String> marked = new HashSet<>();
        for (S3Object marker : list(VERIFIED_PREFIX)) {
            String markerKey = marker.key();
            if (markerKey.startsWith(VERIFIED_PREFIX) && markerKey.endsWith(".ok")) {
                marked.add(BackupService.PREFIX + markerKey.substring(VERIFIED_PREFIX.length(), markerKey.length() - 3));
            }
        }
        Instant cutoff = Instant.now().minus(minAge);
        int deleted = 0;
        for (S3Object object : list(BackupService.PREFIX)) {
            String key = object.key();
            if (!key.startsWith(BackupService.PREFIX)) continue;
            if (!BackupService.isBackupName(key.substring(BackupService.PREFIX.length())) || marked.contains(key)) continue;
            if (object.lastModified() == null || object.lastModified().isAfter(cutoff)) continue;
            s3.deleteObject(DeleteObjectRequest.builder().bucket(bucket).key(key).build());
            deleted++;
        }
        return deleted;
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
