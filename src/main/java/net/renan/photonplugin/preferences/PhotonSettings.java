package net.renan.photonplugin.preferences;

import net.renan.photonplugin.io.PhotonLog;

import java.io.File;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;

import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;

public record PhotonSettings(boolean backupEnabled, boolean autoBackupEnabled, int manualMaxBackups,
                             int autoMaxBackups) {
    public static final int DEFAULT_MAX_BACKUPS = 10;

    public static final int MIN_BACKUPS = 1;
    public static final int MAX_BACKUPS = 100;

    public static final PhotonSettings DEFAULTS = new PhotonSettings(true, true, DEFAULT_MAX_BACKUPS,
            DEFAULT_MAX_BACKUPS);

    private static final Map<File, PhotonSettings> CACHE = new ConcurrentHashMap<>();

    public PhotonSettings {
        manualMaxBackups = Math.clamp(manualMaxBackups, MIN_BACKUPS, MAX_BACKUPS);
        autoMaxBackups = Math.clamp(autoMaxBackups, MIN_BACKUPS, MAX_BACKUPS);
    }

    public static PhotonSettings of(File workspace) {
        return CACHE.computeIfAbsent(workspace.getAbsoluteFile(), w -> load(file(w)));
    }

    public static synchronized void save(File workspace, PhotonSettings settings) throws IOException {
        File key = workspace.getAbsoluteFile();
        write(file(key), settings);
        CACHE.put(key, settings);
    }

    private static Path file(File workspace) {
        return workspace.toPath().resolve(".photon").resolve("settings.properties");
    }

    private static PhotonSettings load(Path file) {
        Properties p = new Properties();
        try (Reader reader = Files.newBufferedReader(file)) {
            p.load(reader);
        } catch (NoSuchFileException e) {
            return DEFAULTS;
        } catch (IOException | IllegalArgumentException e) {
            PhotonLog.warn("Could not read %s; using default settings.", file, e);
            return DEFAULTS;
        }
        PhotonSettings d = DEFAULTS;
        return new PhotonSettings(
                bool(p, "backup.enabled", d.backupEnabled),
                bool(p, "backup.auto.enabled", d.autoBackupEnabled),
                integer(p, "backup.manual.max", d.manualMaxBackups),
                integer(p, "backup.auto.max", d.autoMaxBackups));
    }

    private static void write(Path file, PhotonSettings s) throws IOException {
        Properties p = new Properties();
        p.setProperty("backup.enabled", String.valueOf(s.backupEnabled));
        p.setProperty("backup.auto.enabled", String.valueOf(s.autoBackupEnabled));
        p.setProperty("backup.manual.max", String.valueOf(s.manualMaxBackups));
        p.setProperty("backup.auto.max", String.valueOf(s.autoMaxBackups));

        Path temp = Files.createTempFile(Files.createDirectories(file.getParent()), "settings", ".tmp");
        try {
            try (Writer writer = Files.newBufferedWriter(temp)) {
                p.store(writer, null);
            }
            Files.move(temp, file, ATOMIC_MOVE, REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static boolean bool(Properties p, String key, boolean fallback) {
        return switch (p.getProperty(key, "").strip().toLowerCase(Locale.ROOT)) {
            case "true" -> true;
            case "false" -> false;
            default -> fallback;
        };
    }

    private static int integer(Properties p, String key, int fallback) {
        try {
            return Integer.parseInt(p.getProperty(key, "").strip());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}