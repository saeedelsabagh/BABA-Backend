package com.baba.backup;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import java.util.List;
import org.springframework.security.core.Authentication;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/admin/backups")
@PreAuthorize("hasRole('ADMIN')")
@ConditionalOnProperty(name = "app.backup.enabled", havingValue = "true")
public class BackupController {
    private final BackupService service;
    private final BackupCatalog catalog;
    BackupController(BackupService service, BackupCatalog catalog) { this.service = service; this.catalog = catalog; }

    @PostMapping public ResponseEntity<BackupService.Result> run(Authentication auth,
            @RequestHeader(value = "Idempotency-Key", required = false) String requestKey) {
        if (requestKey != null && !requestKey.matches("[A-Za-z0-9._-]{8,128}"))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid idempotency key");
        var result = service.start(requestKey == null ? null : auth.getName() + ":" + requestKey);
        HttpStatus status = switch (result.status()) {
            case "BUSY" -> HttpStatus.CONFLICT;
            case "RUNNING" -> HttpStatus.ACCEPTED;
            case "FAILED" -> HttpStatus.INTERNAL_SERVER_ERROR;
            case "PARTIAL" -> HttpStatus.BAD_GATEWAY;
            default -> HttpStatus.OK;
        };
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(result);
    }

    @GetMapping("/status") public ResponseEntity<BackupService.Result> status() {
        BackupService.Result result = service.latest();
        return result == null ? ResponseEntity.noContent().build()
                : ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result);
    }

    @GetMapping public ResponseEntity<List<BackupCatalog.Entry>> list() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(catalog.list());
    }

}
