package com.baba.backup;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class TelegramNotifier implements BackupNotifier, AutoCloseable {
    private static final Logger log = LoggerFactory.getLogger(TelegramNotifier.class);
    private static final Pattern TOKEN = Pattern.compile("[0-9]{5,15}:[A-Za-z0-9_-]{20,}");
    private static final Pattern CHAT = Pattern.compile("-?[0-9]{3,20}|@[A-Za-z][A-Za-z0-9_]{4,31}");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final int ATTEMPTS = 3;

    static long retryDelayMillis = 2000;

    private final URI endpoint;
    private final String chatId;
    private final String label;
    private final boolean notifySuccess;
    private final ZoneId zone;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    private final ExecutorService sender = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "telegram-sender");
        thread.setDaemon(true);
        return thread;
    });

    public static TelegramNotifier create(String token, String chatId, String label, boolean notifySuccess, ZoneId zone) {
        return new TelegramNotifier(URI.create("https://api.telegram.org"), token, chatId, label, notifySuccess, zone);
    }

    TelegramNotifier(URI base, String token, String chatId, String label, boolean notifySuccess, ZoneId zone) {
        if (token == null || !TOKEN.matcher(token.strip()).matches()) {
            throw new IllegalArgumentException("TELEGRAM_BOT_TOKEN is missing or invalid");
        }
        if (chatId == null || !CHAT.matcher(chatId.strip()).matches()) {
            throw new IllegalArgumentException("TELEGRAM_CHAT_ID is missing or invalid");
        }
        String cleanLabel = label == null ? "" : label.strip();
        this.endpoint = URI.create(base.toString() + "/bot" + token.strip() + "/sendMessage");
        this.chatId = chatId.strip();
        this.label = cleanLabel.isEmpty() ? "BABA" : cleanLabel.substring(0, Math.min(40, cleanLabel.length()));
        this.notifySuccess = notifySuccess;
        this.zone = zone;
    }

    @Override public void backupFinished(BackupNotice notice) {
        boolean plainSuccess = "SUCCESS".equals(notice.status())
                && (notice.warnings() == null || notice.warnings().isBlank());
        if (plainSuccess && !notifySuccess) return;
        send(format(notice));
    }

    @Override public void backupStale(Instant lastSuccess, Duration age, Duration threshold) {
        send(formatStale(lastSuccess, age, threshold));
    }

    @Override public void close() { sender.shutdown(); }

    String format(BackupNotice notice) {
        StringBuilder text = new StringBuilder();
        boolean warned = notice.warnings() != null && !notice.warnings().isBlank();
        switch (notice.status()) {
            case "SUCCESS" -> text.append(warned ? "⚠️ " : "✅ ").append(label)
                    .append(warned ? " — الـ backup اتعمل بس فيه تنبيهات" : " — الـ backup اتعمل بنجاح");
            case "PARTIAL" -> text.append("⚠️ ").append(label).append(" — الـ backup اتعمل لكن رفعه على R2 فشل");
            default -> text.append("❌ ").append(label).append(" — الـ backup فشل");
        }
        text.append("\n\nالوقت: ").append(TIME.format(notice.startedAt().atZone(zone)));
        if (notice.sizeBytes() > 0) text.append("\nالحجم: ").append(size(notice.sizeBytes()));
        text.append("\nالمدة: ").append(duration(notice.durationMillis()));
        if (notice.name() != null) text.append("\nالملف: ").append(notice.name());
        if ("SUCCESS".equals(notice.status())) {
            if (warned) text.append("\nالتنبيهات: ").append(warnings(notice.warnings()));
        } else {
            text.append("\nالمرحلة: ").append(stage(notice.stage()));
            if (notice.hint() != null) text.append("\nالسبب المحتمل: ").append(notice.hint());
            if (notice.errorType() != null) text.append("\nنوع الخطأ: ").append(notice.errorType());
            if ("PARTIAL".equals(notice.status())) {
                text.append("\n\nالنسخة محفوظة على السيرفر، وهتتعاد محاولة رفعها تلقائياً في الـ backup الجاي (لحد 7 أيام).");
            } else {
                text.append("\n\nالتفاصيل في الـ log على السيرفر (ابحث عن: Backup failed at stage).");
            }
        }
        return text.toString();
    }

    String formatStale(Instant lastSuccess, Duration age, Duration threshold) {
        StringBuilder text = new StringBuilder("🚨 ").append(label)
                .append(" — مفيش backup ناجح من ").append(age.toHours()).append(" ساعة");
        text.append("\nآخر backup ناجح: ")
                .append(lastSuccess == null ? "لسه ما اتعملش أي backup ناجح" : TIME.format(lastSuccess.atZone(zone)));
        text.append("\nالحد المسموح: ").append(threshold.toHours()).append(" ساعة");
        text.append("\n\nتأكد إن التطبيق شغال وإن الـ scheduler شغال، وراجع الـ log على السيرفر.");
        return text.toString();
    }

    private static String stage(String stage) {
        if (stage == null) return "غير معروفة";
        return switch (stage) {
            case "lock" -> "الحصول على القفل (قاعدة البيانات)";
            case "creation" -> "إنشاء النسخة (mysqldump)";
            case "upload" -> "الرفع على R2";
            case "local finalization" -> "نقل النسخة لمجلد النسخ المكتملة";
            case "retention" -> "تنضيف النسخ القديمة";
            default -> stage;
        };
    }

    private static String warnings(String warnings) {
        StringBuilder text = new StringBuilder();
        if (warnings.contains("Cloud retention")) text.append("تنضيف النسخ القديمة على R2 فشل. ");
        if (warnings.contains("Local retention")) text.append("تنضيف النسخ القديمة على السيرفر فشل. ");
        if (text.length() == 0) text.append("تنبيه غير معروف، راجع الـ log. ");
        return text.toString().trim();
    }

    private static String size(long bytes) {
        double value = bytes;
        String[] units = {"B", "KB", "MB", "GB", "TB"};
        int unit = 0;
        while (value >= 1024 && unit < units.length - 1) {
            value /= 1024;
            unit++;
        }
        return unit == 0 ? bytes + " B" : String.format(Locale.ROOT, "%.1f %s", value, units[unit]);
    }

    private static String duration(long millis) {
        long seconds = Math.max(0, millis / 1000);
        if (seconds < 60) return seconds + " ثانية";
        long minutes = seconds / 60;
        if (minutes < 60) return minutes + " دقيقة و " + (seconds % 60) + " ثانية";
        return (minutes / 60) + " ساعة و " + (minutes % 60) + " دقيقة";
    }

    private void send(String text) {
        try {
            sender.execute(() -> deliver(text));
        } catch (RejectedExecutionException error) {
            log.warn("Telegram notification dropped because the notifier is closed");
        }
    }

    private void deliver(String text) {
        String body = "{\"chat_id\":" + quote(chatId) + ",\"text\":" + quote(text) + ",\"disable_web_page_preview\":true}";
        for (int attempt = 1; attempt <= ATTEMPTS; attempt++) {
            try {
                HttpRequest request = HttpRequest.newBuilder(endpoint)
                        .timeout(Duration.ofSeconds(15))
                        .header("Content-Type", "application/json; charset=utf-8")
                        .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                        .build();
                int status = http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
                if (status == 200) {
                    log.info("Telegram notification sent");
                    return;
                }
                if (status != 429 && status < 500) {
                    log.warn("Telegram rejected the notification: HTTP {}", status);
                    return;
                }
                log.warn("Telegram notification attempt {} failed: HTTP {}", attempt, status);
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception error) {
                log.warn("Telegram notification attempt {} failed: {}", attempt, error.getClass().getSimpleName());
            }
            if (attempt < ATTEMPTS) {
                try {
                    Thread.sleep(retryDelayMillis * attempt);
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
        log.warn("Telegram notification could not be delivered");
    }

    static String quote(String value) {
        StringBuilder out = new StringBuilder("\"");
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) out.append(String.format("\\u%04x", (int) c));
                    else out.append(c);
                }
            }
        }
        return out.append('"').toString();
    }
}
