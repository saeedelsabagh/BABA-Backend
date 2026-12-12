package com.baba.backup;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/admin/backups")
@PreAuthorize("hasRole('ADMIN')")
@ConditionalOnProperty(name = "app.backup.management-enabled", havingValue = "true")
@ConditionalOnProperty(name = "app.backup.enabled", havingValue = "true")
class BackupManagementController {
    record Preference(boolean autoDownload) {}
    record Completion(String token, long sizeBytes, String sha256) {}
    private final BackupDeviceService devices;
    private final BackupCatalog catalog;
    private final boolean secureCookie;

    BackupManagementController(BackupDeviceService devices, BackupCatalog catalog,
            @Value("${app.security.cookie-secure:false}") boolean secureCookie) {
        this.devices = devices; this.catalog = catalog; this.secureCookie = secureCookie;
    }

    @PostMapping("/devices") ResponseEntity<Preference> register(Authentication auth, HttpServletRequest request) {
        var registration = devices.register(auth, request);
        var builder = ResponseEntity.ok().cacheControl(CacheControl.noStore());
        if (registration.token() != null) {
            String cookie = ResponseCookie.from(BackupDeviceService.COOKIE, registration.token())
                    .httpOnly(true).secure(secureCookie || request.isSecure()).sameSite("Lax")
                    .path("/api/admin/backups").maxAge(Duration.ofDays(365)).build().toString();
            builder.header(HttpHeaders.SET_COOKIE, cookie);
        }
        return builder.body(new Preference(registration.device().autoDownload()));
    }

    @PutMapping("/devices/me") Preference preference(Authentication auth, HttpServletRequest request,
            @RequestBody Preference preference) {
        return new Preference(devices.preference(devices.require(auth, request), preference.autoDownload()).autoDownload());
    }

    @GetMapping("/pending") ResponseEntity<List<BackupCatalog.Entry>> pending(Authentication auth, HttpServletRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(devices.pending(devices.require(auth, request)));
    }

    @PostMapping("/{name:.+}/claim") BackupDeviceService.Claim claim(Authentication auth,
            HttpServletRequest request, @PathVariable String name) {
        return devices.claim(devices.require(auth, request), name);
    }

    @GetMapping("/{name:.+}/download") void download(Authentication auth, HttpServletRequest request,
            HttpServletResponse response, @PathVariable String name,
            @RequestHeader(value = "X-BABA-Backup-Claim", required = false) String token) throws IOException {
        if (!BackupService.isBackupName(name)) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        var device = devices.require(auth, request);
        devices.requireClaim(device, name, token);
        var entry = catalog.find(name);
        devices.startStream(device, name, token);
        response.setStatus(200);
        response.setContentType(name.endsWith(BackupCrypto.SUFFIX)
                ? MediaType.APPLICATION_OCTET_STREAM_VALUE : "application/gzip");
        response.setContentLengthLong(entry.sizeBytes());
        response.setHeader(HttpHeaders.CACHE_CONTROL, CacheControl.noStore().getHeaderValue());
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION,
                ContentDisposition.attachment().filename(name).build().toString());
        try {
            try (var input = catalog.open(name)) { input.transferTo(response.getOutputStream()); }
            response.flushBuffer();
            devices.served(device, name, token);
        } catch (IOException | RuntimeException error) {
            devices.abortStream(device, name, token);
            throw error;
        }
    }

    @PostMapping("/{name:.+}/complete") ResponseEntity<Void> complete(Authentication auth,
            HttpServletRequest request, @PathVariable String name, @RequestBody Completion completion) {
        if (!BackupService.isBackupName(name)) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        devices.complete(devices.require(auth, request), name, completion.token(),
                completion.sizeBytes(), completion.sha256());
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{name:.+}/claim") ResponseEntity<Void> release(Authentication auth,
            HttpServletRequest request, @PathVariable String name,
            @RequestHeader(value = "X-BABA-Backup-Claim", required = false) String token) {
        if (!BackupService.isBackupName(name)) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        var device = devices.require(auth, request);
        devices.release(device, name, token);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{name:.+}/claim") BackupDeviceService.ClaimState claimState(Authentication auth,
            HttpServletRequest request, @PathVariable String name,
            @RequestHeader(value = "X-BABA-Backup-Claim", required = false) String token) {
        if (!BackupService.isBackupName(name)) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return devices.claimState(devices.require(auth, request), name, token);
    }
}
