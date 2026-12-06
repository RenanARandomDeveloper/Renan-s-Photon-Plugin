package net.renan.photonplugin.preferences;

import net.renan.photonplugin.io.PhotonLog;

import java.io.File;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.MalformedInputException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.UnaryOperator;

import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;

public record PhotonSettings(boolean backupEnabled, boolean autoBackupEnabled, int manualMaxBackups,
                             int autoMaxBackups, boolean preloadEnabled, List<String> preloadFiles) {
    public static final int DEFAULT_MAX_BACKUPS = 10;

    public static final int MIN_BACKUPS = 1;
    public static final int MAX_BACKUPS = 100;

    public static final PhotonSettings DEFAULTS = new PhotonSettings(true, true, DEFAULT_MAX_BACKUPS,
            DEFAULT_MAX_BACKUPS, false, List.of());

    private static final Map<File, PhotonSettings> CACHE = new ConcurrentHashMap<>();

    public PhotonSettings {
        manualMaxBackups = Math.clamp(manualMaxBackups, MIN_BACKUPS, MAX_BACKUPS);
        autoMaxBackups = Math.clamp(autoMaxBackups, MIN_BACKUPS, MAX_BACKUPS);
        preloadFiles = Objects.requireNonNullElse(preloadFiles, List.<String>of()).stream()
                .filter(PhotonSettings::isFileName).distinct().toList();
    }

    // For the UI: an unreadable file gives the defaults without caching them or writing over the file
    public static PhotonSettings of(File workspace) {
        try {
            return current(workspace);
        } catch (IOException e) {
            PhotonLog.warn("Could not read %s; using default settings.", file(workspace.getAbsoluteFile()), e);
            return DEFAULTS;
        }
    }

    public static PhotonSettings current(File workspace) throws IOException {
        File key = workspace.getAbsoluteFile();
        PhotonSettings cached = CACHE.get(key);
        if (cached == null) {
            PhotonSettings loaded = load(file(key));
            PhotonSettings raced = CACHE.putIfAbsent(key, loaded);
            cached = raced != null ? raced : loaded;
        }
        return cached;
    }

    public static synchronized void save(File workspace, PhotonSettings settings) throws IOException {
        File key = workspace.getAbsoluteFile();
        write(file(key), settings);
        CACHE.put(key, settings);
    }

    public static synchronized PhotonSettings update(File workspace, UnaryOperator<PhotonSettings> change)
            throws IOException {
        PhotonSettings current = current(workspace);
        PhotonSettings next = change.apply(current);
        if (!next.equals(current)) {
            save(workspace, next);
        }
        return next;
    }

    private static boolean isFileName(String name) {
        return name != null && !name.isBlank() && name.indexOf('/') < 0 && name.indexOf('\\') < 0;
    }

    private static Path file(File workspace) {
        return workspace.toPath().resolve(".photon").resolve("settings.properties");
    }

    // A missing or corrupt file means defaults; a real read failure propagates so it is never mistaken for them.
    private static PhotonSettings load(Path file) throws IOException {
        Properties p = new Properties();
        try (Reader reader = Files.newBufferedReader(file)) {
            p.load(reader);
        } catch (NoSuchFileException e) {
            return DEFAULTS;
        } catch (MalformedInputException | IllegalArgumentException e) {
            PhotonLog.warn("Corrupt settings in %s; using default settings.", file, e);
            return DEFAULTS;
        }
        PhotonSettings d = DEFAULTS;
        List<String> preloadFiles = new ArrayList<>();
        for (int i = 0; p.getProperty("preload.file." + i) instanceof String name; i++) {
            preloadFiles.add(name);
        }
        return new PhotonSettings(
                bool(p, "backup.enabled", d.backupEnabled),
                bool(p, "backup.auto.enabled", d.autoBackupEnabled),
                integer(p, "backup.manual.max", d.manualMaxBackups),
                integer(p, "backup.auto.max", d.autoMaxBackups),
                bool(p, "preload.enabled", d.preloadEnabled),
                preloadFiles);
    }

    private static void write(Path file, PhotonSettings s) throws IOException {
        Properties p = new Properties();
        p.setProperty("backup.enabled", String.valueOf(s.backupEnabled));
        p.setProperty("backup.auto.enabled", String.valueOf(s.autoBackupEnabled));
        p.setProperty("backup.manual.max", String.valueOf(s.manualMaxBackups));
        p.setProperty("backup.auto.max", String.valueOf(s.autoMaxBackups));
        p.setProperty("preload.enabled", String.valueOf(s.preloadEnabled));
        for (int i = 0; i < s.preloadFiles.size(); i++) {
            p.setProperty("preload.file." + i, s.preloadFiles.get(i));
        }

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

    public PhotonSettings withPreloadFiles(List<String> files) {
        return new PhotonSettings(backupEnabled, autoBackupEnabled, manualMaxBackups, autoMaxBackups, preloadEnabled,
                files);
    }
}
