package com.baba.backup;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.http.AbortableInputStream;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.AbortMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.CompleteMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.CreateMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.CreateMultipartUploadResponse;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Object;
import software.amazon.awssdk.services.s3.model.UploadPartRequest;
import software.amazon.awssdk.services.s3.model.UploadPartResponse;

class R2BackupStoreTest {
    @TempDir Path temp;
    private static final String NAME = "baba-20260101T030000Z-00000000000000000000000000000000.sql.gz";
    private static final String KEY = BackupService.PREFIX + NAME;

    private static String sha256(Path file) throws Exception {
        return java.util.HexFormat.of().formatHex(
                java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
    }

    private static void heads(S3Client client, long size) {
        heads(client, size, "0".repeat(64));
    }

    private static void heads(S3Client client, long size, String sha256) {
        when(client.headObject(any(HeadObjectRequest.class))).thenAnswer(invocation -> {
            HeadObjectRequest request = invocation.getArgument(0);
            return request.key().startsWith(R2BackupStore.VERIFIED_PREFIX)
                    ? HeadObjectResponse.builder().contentLength(8L).metadata(Map.of("size", Long.toString(size), "sha256", sha256)).build()
                    : HeadObjectResponse.builder().contentLength(size).build();
        });
    }

    private static void remote(S3Client client, Path file) {
        when(client.getObject(any(GetObjectRequest.class))).thenAnswer(invocation ->
                new ResponseInputStream<>(GetObjectResponse.builder().build(),
                        AbortableInputStream.create(new java.io.ByteArrayInputStream(Files.readAllBytes(file)))));
    }

    @Test void smallUploadRequiresDataAndMarkerVerificationWithoutPublicAcl() throws Exception {
        S3Client client = mock(S3Client.class);
        Path file = Files.writeString(temp.resolve("dump.sql.gz"), "compressed");
        heads(client, Files.size(file), sha256(file));
        remote(client, file);
        new R2BackupStore(client, "baba", temp).uploadAndVerify(KEY, file, Files.size(file), sha256(file));
        ArgumentCaptor<PutObjectRequest> requests = ArgumentCaptor.forClass(PutObjectRequest.class);
        verify(client, times(2)).putObject(requests.capture(), any(RequestBody.class));
        assertEquals(KEY, requests.getAllValues().get(0).key());
        assertEquals(R2BackupStore.VERIFIED_PREFIX + NAME + ".ok", requests.getAllValues().get(1).key());
        String expectedHash = java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
        assertEquals(expectedHash, requests.getAllValues().get(1).metadata().get("sha256"));
        assertTrue(requests.getAllValues().stream().allMatch(request -> request.acl() == null));
        verify(client, times(2)).headObject(any(HeadObjectRequest.class));
        verify(client).getObject(any(GetObjectRequest.class));
    }

    @Test void mismatchedCloudSizeNeverWritesSuccessMarker() throws Exception {
        S3Client client = mock(S3Client.class);
        Path file = Files.writeString(temp.resolve("dump.sql.gz"), "compressed");
        when(client.headObject(any(HeadObjectRequest.class)))
                .thenReturn(HeadObjectResponse.builder().contentLength(1L).build());
        assertThrows(IllegalStateException.class, () ->
                new R2BackupStore(client, "baba", temp).uploadAndVerify(KEY, file, Files.size(file), sha256(file)));
        verify(client, times(1)).putObject(any(PutObjectRequest.class), any(RequestBody.class));
    }

    @Test void multipartCompletesThenVerifiesAndMarksSuccess() throws Exception {
        S3Client client = mock(S3Client.class);
        Path file = temp.resolve("large.sql.gz");
        try (RandomAccessFile random = new RandomAccessFile(file.toFile(), "rw")) {
            random.setLength(6L * 1024 * 1024);
            random.seek(0); random.write(11);
            random.seek(5L * 1024 * 1024); random.write(22);
        }
        long size = Files.size(file);
        when(client.createMultipartUpload(any(CreateMultipartUploadRequest.class)))
                .thenReturn(CreateMultipartUploadResponse.builder().uploadId("upload-1").build());
        when(client.uploadPart(any(UploadPartRequest.class), any(RequestBody.class)))
                .thenAnswer(invocation -> {
                    UploadPartRequest request = invocation.getArgument(0);
                    RequestBody body = invocation.getArgument(1);
                    try (var stream = body.contentStreamProvider().newStream()) {
                        byte[] bytes = stream.readAllBytes();
                        assertEquals(request.contentLength(), bytes.length);
                        assertEquals(request.partNumber() == 1 ? 11 : 22, bytes[0]);
                    }
                    return UploadPartResponse.builder().eTag("etag").build();
                });
        heads(client, size, sha256(file));
        remote(client, file);
        new R2BackupStore(client, "baba", temp, 5L * 1024 * 1024).uploadAndVerify(KEY, file, size, sha256(file));
        verify(client, times(2)).uploadPart(any(UploadPartRequest.class), any(RequestBody.class));
        verify(client).completeMultipartUpload(any(CompleteMultipartUploadRequest.class));
        verify(client, never()).abortMultipartUpload(any(AbortMultipartUploadRequest.class));
        verify(client).putObject(argThat((PutObjectRequest request) -> request.key().startsWith(R2BackupStore.VERIFIED_PREFIX)), any(RequestBody.class));
        long overFiveGiB = 5L * 1024 * 1024 * 1024 + 1;
        long partSize = new R2BackupStore(client, "baba", temp).partSizeFor(overFiveGiB);
        assertTrue((overFiveGiB + partSize - 1) / partSize > 1);
        assertTrue((overFiveGiB + partSize - 1) / partSize <= 10_000);
    }

    @Test void failedMultipartAbortsAndDoesNotMarkSuccess() throws Exception {
        S3Client client = mock(S3Client.class);
        Path file = temp.resolve("large.sql.gz");
        try (RandomAccessFile random = new RandomAccessFile(file.toFile(), "rw")) { random.setLength(6L * 1024 * 1024); }
        when(client.createMultipartUpload(any(CreateMultipartUploadRequest.class)))
                .thenReturn(CreateMultipartUploadResponse.builder().uploadId("upload-2").build());
        when(client.uploadPart(any(UploadPartRequest.class), any(RequestBody.class)))
                .thenThrow(new IllegalStateException("upload failed"));
        assertThrows(IllegalStateException.class, () ->
                new R2BackupStore(client, "baba", temp, 5L * 1024 * 1024).uploadAndVerify(KEY, file, Files.size(file), sha256(file)));
        verify(client).abortMultipartUpload(any(AbortMultipartUploadRequest.class));
        verify(client, never()).completeMultipartUpload(any(CompleteMultipartUploadRequest.class));
        verify(client, never()).putObject(any(PutObjectRequest.class), any(RequestBody.class));
    }

    @Test void retentionListingIgnoresUnmarkedObjects() throws Exception {
        S3Client client = mock(S3Client.class);
        Path remoteFile = Files.writeString(temp.resolve("cloud-object"), "ten-bytes!");
        String marker = R2BackupStore.VERIFIED_PREFIX + NAME + ".ok";
        when(client.listObjectsV2(any(ListObjectsV2Request.class))).thenAnswer(invocation -> {
            ListObjectsV2Request request = invocation.getArgument(0);
            return request.prefix().equals(R2BackupStore.VERIFIED_PREFIX)
                    ? ListObjectsV2Response.builder().contents(S3Object.builder().key(marker).build()).build()
                    : ListObjectsV2Response.builder().contents(
                            S3Object.builder().key(KEY).size(10L).build(),
                            S3Object.builder().key(BackupService.PREFIX + "baba-20260102T030000Z-00000000000000000000000000000000.sql.gz").size(10L).build()).build();
        });
        heads(client, 10L, sha256(remoteFile));
        remote(client, remoteFile);
        assertEquals(List.of(KEY), new R2BackupStore(client, "baba", temp).listKeys());
    }

    @Test void legacyCloudBackupIsMarkedOnlyWhenCompletedLocalCopyMatches() throws Exception {
        S3Client client = mock(S3Client.class);
        Path local = temp.resolve(NAME);
        try (GZIPOutputStream gzip = new GZIPOutputStream(Files.newOutputStream(local))) {
            gzip.write("CREATE TABLE sample (id INT);".getBytes());
        }
        when(client.listObjectsV2(any(ListObjectsV2Request.class))).thenAnswer(invocation -> {
            ListObjectsV2Request request = invocation.getArgument(0);
            return request.prefix().equals(R2BackupStore.VERIFIED_PREFIX)
                    ? ListObjectsV2Response.builder().build()
                    : ListObjectsV2Response.builder().contents(S3Object.builder().key(KEY).size(Files.size(local)).build()).build();
        });
        heads(client, Files.size(local), sha256(local));
        remote(client, local);
        assertEquals(List.of(KEY), new R2BackupStore(client, "baba", temp).listKeys());
        verify(client).putObject(argThat((PutObjectRequest request) -> request.key().startsWith(R2BackupStore.VERIFIED_PREFIX)), any(RequestBody.class));
    }

    @Test void sameSizeButDifferentRemoteContentCannotBeMarked() throws Exception {
        S3Client client = mock(S3Client.class);
        Path local = Files.writeString(temp.resolve(NAME), "local");
        Path remote = Files.writeString(temp.resolve("remote"), "other");
        heads(client, Files.size(local));
        remote(client, remote);
        assertThrows(IllegalStateException.class, () ->
                new R2BackupStore(client, "baba", temp).recover(KEY, local, Files.size(local), sha256(local)));
        verify(client, never()).putObject(any(PutObjectRequest.class), any(RequestBody.class));
    }

    @Test void successfulUploadResponseWithCorruptRemoteContentCannotBeMarked() throws Exception {
        S3Client client = mock(S3Client.class);
        Path local = Files.writeString(temp.resolve("local.sql.gz"), "local");
        Path remote = Files.writeString(temp.resolve("remote.sql.gz"), "other");
        heads(client, Files.size(local));
        remote(client, remote);
        assertThrows(IllegalStateException.class, () ->
                new R2BackupStore(client, "baba", temp).uploadAndVerify(KEY, local, Files.size(local), sha256(local)));
        verify(client).putObject(argThat((PutObjectRequest request) -> request.key().equals(KEY)), any(RequestBody.class));
        verify(client, never()).putObject(argThat((PutObjectRequest request) -> request.key().startsWith(R2BackupStore.VERIFIED_PREFIX)), any(RequestBody.class));
    }

    @Test void mismatchedMarkerChecksumDoesNotReportUploadSuccess() throws Exception {
        S3Client client = mock(S3Client.class);
        Path local = Files.writeString(temp.resolve("local.sql.gz"), "local");
        heads(client, Files.size(local), "f".repeat(64));
        remote(client, local);
        assertThrows(IllegalStateException.class, () ->
                new R2BackupStore(client, "baba", temp).uploadAndVerify(KEY, local, Files.size(local), sha256(local)));
    }

    @Test void invalidMarkerIsReportedAsUnverified() {
        S3Client client = mock(S3Client.class);
        String marker = R2BackupStore.VERIFIED_PREFIX + NAME + ".ok";
        when(client.listObjectsV2(any(ListObjectsV2Request.class))).thenAnswer(invocation -> {
            ListObjectsV2Request request = invocation.getArgument(0);
            return request.prefix().equals(R2BackupStore.VERIFIED_PREFIX)
                    ? ListObjectsV2Response.builder().contents(S3Object.builder().key(marker).build()).build()
                    : ListObjectsV2Response.builder().contents(S3Object.builder().key(KEY).size(5L).build()).build();
        });
        when(client.headObject(any(HeadObjectRequest.class)))
                .thenReturn(HeadObjectResponse.builder().metadata(Map.of("size", "5")).build());
        assertEquals(List.of(KEY), new R2BackupStore(client, "baba", null).unverifiedKeys());
    }

    @Test void cloudOnlyOrphanIsInspectedButNeverMarkedVerified() throws Exception {
        S3Client client = mock(S3Client.class);
        Path cloud = temp.resolve("orphan.gz");
        try (GZIPOutputStream gzip = new GZIPOutputStream(Files.newOutputStream(cloud))) {
            gzip.write("CREATE TABLE sample (id INT);".getBytes());
        }
        heads(client, Files.size(cloud));
        remote(client, cloud);
        var inspected = new R2BackupStore(client, "baba", null).inspectOrphan(KEY);
        assertEquals(Files.size(cloud), inspected.sizeBytes());
        assertEquals(sha256(cloud), inspected.sha256());
        verify(client, never()).putObject(any(PutObjectRequest.class), any(RequestBody.class));
    }
}
