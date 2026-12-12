package com.baba.backup;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "app.backup.enabled", havingValue = "true")
final class BackupRecoverySchedule {
    private final BackupService service;
    BackupRecoverySchedule(BackupService service) { this.service = service; }

    @Scheduled(fixedDelayString = "${app.backup.retry-interval:PT1H}", initialDelayString = "PT1M")
    void maintenance() { service.maintenance(); }
}
