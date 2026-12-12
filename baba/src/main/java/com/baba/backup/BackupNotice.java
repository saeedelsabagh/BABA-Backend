package com.baba.backup;

import java.time.Instant;
import java.util.Locale;

record BackupNotice(String status, String stage, String errorType, String hint, Instant startedAt,
                    long durationMillis, long sizeBytes, String warnings, String name) {

    static BackupNotice success(BackupService.Result result) {
        return new BackupNotice(result.status(), null, null, null, result.startedAt(), result.durationMillis(),
                result.sizeBytes(), result.error(), nameOf(result));
    }

    static BackupNotice failure(BackupService.Result result, String stage, Throwable error) {
        return new BackupNotice(result.status(), stage, error.getClass().getSimpleName(), hintFor(stage, error),
                result.startedAt(), result.durationMillis(), result.sizeBytes(), null, nameOf(result));
    }

    private static String nameOf(BackupService.Result result) {
        String source = result.cloudKey() != null ? result.cloudKey() : result.localFile();
        if (source == null) return null;
        int slash = Math.max(source.lastIndexOf('/'), source.lastIndexOf('\\'));
        String name = source.substring(slash + 1);
        return BackupService.isBackupName(name) ? name : null;
    }

    static String hintFor(String stage, Throwable error) {
        boolean upload = "upload".equals(stage);
        for (Throwable current = error; current != null; current = current.getCause()) {
            String message = current.getMessage();
            String text = message == null ? "" : message.toLowerCase(Locale.ROOT);
            if (text.contains("not enough disk space") || text.contains("no space left")) {
                return "المساحة على الديسك مش كفاية";
            }
            if (upload) {
                if (text.contains("access denied") || text.contains("forbidden") || text.contains("invalidaccesskey")
                        || text.contains("signaturedoesnotmatch")) {
                    return "مفاتيح R2 غلط أو ملهاش صلاحية الكتابة على الـ bucket";
                }
                if (text.contains("nosuchbucket")) return "اسم الـ bucket غلط";
                if (text.contains("checksum") || text.contains("size verification")) {
                    return "الملف اترفع على R2 بس فشل التحقق من سلامته";
                }
            } else {
                if (text.contains("access denied")) {
                    return "اليوزر أو الباسورد بتاع قاعدة البيانات غلط، أو ملوش صلاحيات الـ backup";
                }
                if (text.contains("unknown database")) return "اسم قاعدة البيانات غلط";
                if (text.contains("executable not found") || text.contains("not executable")) {
                    return "ملف mysqldump مش موجود أو مش قابل للتنفيذ";
                }
                if (text.contains("empty sql")) return "mysqldump ما رجّعش أي بيانات";
            }
            if (text.contains("timed out") || current instanceof java.net.SocketTimeoutException) {
                return "العملية خدت وقت أكتر من المسموح";
            }
            if (text.contains("communications link failure") || text.contains("connection refused")
                    || current instanceof java.net.ConnectException || current instanceof java.net.UnknownHostException) {
                return upload ? "مشكلة اتصال بـ R2 (النت أو الـ endpoint)" : "تعذّر الاتصال بقاعدة البيانات";
            }
        }
        return null;
    }
}
