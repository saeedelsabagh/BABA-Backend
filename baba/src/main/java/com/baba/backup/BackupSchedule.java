package com.baba.backup;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "app.backup.enabled", havingValue = "true")
@ConditionalOnProperty(name = "app.backup.schedule-enabled", havingValue = "true")
final class BackupSchedule {
    private final BackupService service;
    BackupSchedule(BackupService service) { this.service = service; }
    @Scheduled(cron = "${app.backup.cron:0 0 23 * * *}", zone = "${app.backup.zone:Africa/Cairo}")
    void daily() { service.start(); }

}
