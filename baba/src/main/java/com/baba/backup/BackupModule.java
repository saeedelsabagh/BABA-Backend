package com.baba.backup;

import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;
import software.amazon.awssdk.core.client.config.ClientOverrideConfiguration;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.time.ZoneId;

@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "app.backup.enabled", havingValue = "true")
public class BackupModule {
    @Bean BackupCrypto backupCrypto(@Value("${BABA_BACKUP_AES_KEY:}") String key) {
        if (key.isBlank()) throw new IllegalArgumentException("Set BABA_BACKUP_AES_KEY before enabling backups");
        return new BackupCrypto(key);
    }

    @Bean
    BackupSettings backupSettings(
            @Value("${app.backup.directory:backups}") String directory,
            @Value("${app.backup.mysqldump-path:}") String executable,
            @Value("${spring.datasource.url}") String jdbcUrl,
            @Value("${spring.datasource.username}") String username,
            @Value("${spring.datasource.password}") String password,
            @Value("${R2_ENDPOINT:}") String endpoint,
            @Value("${R2_ACCESS_KEY_ID:}") String accessKey,
            @Value("${R2_SECRET_ACCESS_KEY:}") String secretKey,
            @Value("${R2_BUCKET_NAME:baba}") String bucket,
            @Value("${R2_REGION:auto}") String region,
            @Value("${app.backup.retention:7}") int retention,
            @Value("${app.backup.timeout-minutes:30}") long timeoutMinutes) {
        if (executable.isBlank()) throw new IllegalArgumentException("Configure MYSQLDUMP_PATH before enabling backups");
        return new BackupSettings(Path.of(directory).toAbsolutePath(), Path.of(executable).toAbsolutePath(),
                jdbcUrl, username, password, endpoint, accessKey, secretKey, bucket, region,
                retention, Duration.ofMinutes(timeoutMinutes));
    }

    @Bean(destroyMethod = "close")
    S3Client backupS3Client(BackupSettings settings) {
        return S3Client.builder().endpointOverride(URI.create(settings.endpoint()))
                .region(Region.of(settings.region()))
                .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
                .responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED)
                .overrideConfiguration(ClientOverrideConfiguration.builder()
                        .apiCallAttemptTimeout(Duration.ofMinutes(10))
                        .apiCallTimeout(Duration.ofHours(2))
                        .build())
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(settings.accessKey(), settings.secretKey())))
                .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true)
                        .chunkedEncodingEnabled(false).build()).build();
    }

    @Bean BackupStore backupStore(S3Client s3, BackupSettings settings, BackupCrypto crypto) {
        return new R2BackupStore(s3, settings.bucket(), settings.directory(), crypto);
    }
    @Bean BackupLock backupLock(DataSource dataSource) { return new MysqlBackupLock(dataSource); }
    @Bean BackupNotifier backupNotifier(
            @Value("${app.backup.telegram.enabled:false}") boolean enabled,
            @Value("${TELEGRAM_BOT_TOKEN:}") String token,
            @Value("${TELEGRAM_CHAT_ID:}") String chatId,
            @Value("${app.backup.telegram.label:BABA}") String label,
            @Value("${app.backup.telegram.notify-success:true}") boolean notifySuccess,
            @Value("${app.backup.zone:Africa/Cairo}") String zone) {
        return enabled ? TelegramNotifier.create(token, chatId, label, notifySuccess, ZoneId.of(zone)) : BackupNotifier.NONE;
    }

    @Bean BackupService backupService(BackupSettings settings, BackupStore store, BackupLock lock, BackupNotifier notifier,
            BackupCrypto crypto,
            @Value("${app.backup.min-free-space-mb:500}") long minFreeSpaceMb,
            @Value("${app.backup.schedule-enabled:false}") boolean scheduleEnabled) {
        return new BackupService(settings, new MysqlDump(settings, minFreeSpaceMb * 1024L * 1024L, crypto),
                store, lock, notifier, scheduleEnabled, crypto);
    }

    @Bean
    @ConditionalOnExpression("${app.backup.schedule-enabled:false} and ${app.backup.telegram.enabled:false}")
    BackupWatchdog backupWatchdog(BackupService service, BackupNotifier notifier,
            @Value("${app.backup.telegram.stale-after-hours:26}") long staleAfterHours) {
        return new BackupWatchdog(service, notifier, Duration.ofHours(staleAfterHours));
    }
}
