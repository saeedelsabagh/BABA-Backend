package com.baba.backup;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/backups")
@PreAuthorize("hasRole('ADMIN')")
@ConditionalOnProperty(name = "app.backup.enabled", havingValue = "true")
public class BackupController {
    private final BackupService service;
    BackupController(BackupService service) { this.service = service; }

    @PostMapping public ResponseEntity<BackupService.Result> run() {
        var result = service.run();
        HttpStatus status = switch (result.status()) {
            case "BUSY" -> HttpStatus.CONFLICT;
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
}
