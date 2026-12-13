package net.renan.photonplugin.viewer.ui;

import net.renan.photonplugin.io.PhotonLog;
import net.renan.photonplugin.viewer.common.render.asset.DefaultAssetInstaller;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

// Remembers the divider share of a workspace in preview.properties, inside the folder of the installed assets. It
// writes in the background, one write at a time and through a temporary file, and passes every change on to the other
// splits of the workspace.
final class PreviewSettings {
    private static final String FILE_NAME = "preview.properties";
    private static final String SHARE_KEY = "browserShare";
    private static final Map<Path, PreviewSettings> BY_FILE = new ConcurrentHashMap<>();
    private static final ExecutorService WRITER =
            Executors.newSingleThreadExecutor(Thread.ofVirtual().name("photon-viewer-settings").factory());

    private final Path file;
    private final Set<PreviewSplit> splits = Collections.newSetFromMap(new WeakHashMap<>());
    private Double share;

    private PreviewSettings(Path file) {
        this.file = file;
        // A saved share outside the allowed range is ignored.
        String raw = read().getProperty(SHARE_KEY);
        if (raw != null) {
            try {
                double value = Double.parseDouble(raw.trim());
                share = PreviewSplit.isValidShare(value) ? value : null;
            } catch (NumberFormatException ignored) {
            }
        }
    }

    static PreviewSettings of(File workspaceFolder) {
        Path file = workspaceFolder.toPath().toAbsolutePath().normalize()
                .resolve(DefaultAssetInstaller.INSTALLED_FOLDER_NAME).resolve(FILE_NAME);
        return BY_FILE.computeIfAbsent(file, PreviewSettings::new);
    }

    Double share() {
        return share;
    }

    void join(PreviewSplit split) {
        splits.add(split);
    }

    void publish(PreviewSplit source, Double value) {
        share = value;
        WRITER.execute(() -> {
            Properties properties = read();
            if (value == null) {
                properties.remove(SHARE_KEY);
            } else {
                properties.setProperty(SHARE_KEY, value.toString());
            }
            write(properties);
        });
        for (PreviewSplit split : splits) {
            if (split != source) {
                split.adopt(value);
            }
        }
    }

    private Properties read() {
        Properties properties = new Properties();
        try (InputStream in = Files.newInputStream(file)) {
            properties.load(in);
        } catch (NoSuchFileException ignored) {
        } catch (IOException | IllegalArgumentException e) {
            PhotonLog.warn("FX viewer: couldn't read " + file + " (" + e.getMessage() + ")");
        }
        return properties;
    }

    private void write(Properties properties) {
        try {
            if (properties.isEmpty()) {
                Files.deleteIfExists(file);
                return;
            }
            Files.createDirectories(file.getParent());
            Path temp = file.resolveSibling(FILE_NAME + ".tmp");
            try (OutputStream out = Files.newOutputStream(temp)) {
                properties.store(out, null);
            }
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            PhotonLog.warn("FX viewer: couldn't save " + file + " (" + e.getMessage() + ")");
        }
    }
}
