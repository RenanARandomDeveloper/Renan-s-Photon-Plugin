package net.renan.photonplugin.backup;

import java.io.File;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class BackupNaming {
    private static final String PREFIX = "backup_";
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss-SSS");
    // Accepts backup_yyyy-MM-dd (the day's automatic folder) and backup_yyyy-MM-dd_HH-mm-ss-SSS (manual),
    // with an optional -N suffix (tie-breaker for identical names) and an optional .zip.
    private static final Pattern BACKUP_NAME = Pattern.compile(
            PREFIX + "(\\d{4}-\\d{2}-\\d{2}(?:_\\d{2}-\\d{2}-\\d{2}-\\d{3})?)(?:-\\d+)?(?:\\.zip)?", Pattern.CASE_INSENSITIVE);

    private BackupNaming() {
    }

    public static String todayAutomaticFolderName() {
        return dayFolderName(LocalDate.now());
    }

    public static String dayFolderName(LocalDate day) {
        return PREFIX + day;
    }

    public static String timeFolderName(LocalDateTime timestamp) {
        return PREFIX + timestamp.format(TIME_FORMAT);
    }

    public static boolean matches(String name) {
        if (name == null) return false;
        Matcher matcher = BACKUP_NAME.matcher(name);
        if (!matcher.matches()) return false;
        String raw = matcher.group(1);
        try {
            if (raw.length() > 10) LocalDateTime.parse(raw, TIME_FORMAT);
            else LocalDate.parse(raw);
            return true;
        } catch (DateTimeParseException ignored) {
            return false;
        }
    }

    public static boolean isZip(String name) {
        return name.regionMatches(true, name.length() - 4, ".zip", 0, 4);
    }

    public static String baseName(String name) {
        return isZip(name) ? name.substring(0, name.length() - 4) : name;
    }

    public static LocalDateTime getBackupCreationDate(File file) {
        if (file == null) return LocalDateTime.now();
        Matcher matcher = BACKUP_NAME.matcher(file.getName());
        if (matcher.matches()) {
            String raw = matcher.group(1);
            try {
                return raw.length() > 10 ? LocalDateTime.parse(raw, TIME_FORMAT) : LocalDate.parse(raw).atStartOfDay();
            } catch (DateTimeParseException ignored) {
                // impossible date in the name (e.g. month 13): fall back to lastModified
            }
        }
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(file.lastModified()), ZoneId.systemDefault());
    }
}
