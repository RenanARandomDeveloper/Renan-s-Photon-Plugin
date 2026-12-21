package net.renan.photonplugin.viewer.ui;

import net.renan.photonplugin.viewer.common.PreviewMode;
import net.renan.photonplugin.viewer.common.render.asset.DefaultAssetInstaller;

import javax.swing.*;
import java.awt.*;
import java.awt.event.HierarchyEvent;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

// Puts the FX preview next to a file browser in a split pane and keeps the preview showing the file selected in the
// browser. NeoForge and Forge projects keep their run assets in different folders.
public final class FxPreviewAttacher {
    // Where the project's run assets are, relative to the workspace folder: NeoForge (ldlib2) and Forge (ldlib)
    private static final String RUN_ASSETS_DIR = "run/ldlib2/assets";
    private static final String RUN_ASSETS_DIR_FORGE = "run/ldlib/assets";
    // How often the browser's selection is read while the preview is showing
    private static final int SELECTION_POLL_MILLIS = 150;

    private FxPreviewAttacher() {
    }

    // Starts finding out whether Chromium works here, so the first viewer already knows (see PreviewBackend.warmUp).
    // window: MCreator's window, where the check's page runs. Call on the event thread.
    public static void warmUpBackend(Window window) {
        PreviewBackend.warmUp(window);
    }

    public static JSplitPane attach(Component browser, Supplier<List<File>> selectedFiles,
                                    Supplier<List<File>> assetRoots) {
        return attach(browser, selectedFiles, assetRoots, PreviewMode.NEOFORGE);
    }

    public static JSplitPane attach(Component browser, Supplier<List<File>> selectedFiles,
                                    Supplier<List<File>> assetRoots, PreviewMode mode) {
        FXPreviewPanel preview = new FXPreviewPanel(assetRoots, mode);
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, browser, preview);
        split.setOpaque(false);
        split.setContinuousLayout(true);
        split.setOneTouchExpandable(true);
        split.setDividerSize(6);
        split.setBorder(BorderFactory.createEmptyBorder());
        installProportionalDivider(split);
        installSelectionSync(split, new SelectionSync(preview, selectedFiles));
        return split;
    }

    public static void installProportionalDivider(JSplitPane split) {
        PreviewSplit.proportional(split);
    }

    // Finds the workspace folder from the asset roots: the parent of the installed defaults folder, or three levels
    // above run/ldlib2/assets (or run/ldlib/assets). Null if no root matches
    static File workspaceOf(List<File> assetRoots) {
        if (assetRoots == null) {
            return null;
        }
        for (File root : assetRoots) {
            if (DefaultAssetInstaller.INSTALLED_FOLDER_NAME.equals(root.getName())) {
                return root.getParentFile();
            }
            Path path = root.toPath();
            if (path.endsWith(RUN_ASSETS_DIR) || path.endsWith(RUN_ASSETS_DIR_FORGE)) {
                return path.getParent().getParent().getParent().toFile();
            }
        }
        return null;
    }

    public static List<File> workspaceAssetRoots(File workspaceFolder) {
        return workspaceAssetRoots(workspaceFolder, PreviewMode.NEOFORGE);
    }

    // The folders the preview reads assets from: the installed default assets, if they're installed, and the run assets
    // of the mode, which are added even if that folder doesn't exist yet
    public static List<File> workspaceAssetRoots(File workspaceFolder, PreviewMode mode) {
        if (workspaceFolder == null) {
            return List.of();
        }
        List<File> roots = new ArrayList<>();
        File installedDefaults = new File(workspaceFolder, DefaultAssetInstaller.INSTALLED_FOLDER_NAME);
        if (installedDefaults.isDirectory()) {
            roots.add(installedDefaults);
        }
        roots.add(new File(workspaceFolder, mode == PreviewMode.FORGE ? RUN_ASSETS_DIR_FORGE : RUN_ASSETS_DIR));
        return roots;
    }

    // Reads the selection only while the host is showing; hiding it also clears the preview
    private static void installSelectionSync(JComponent host, SelectionSync sync) {
        Timer timer = new Timer(SELECTION_POLL_MILLIS, e -> sync.sync());
        host.addHierarchyListener(e -> {
            if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) == 0) {
                return;
            }
            if (host.isShowing()) {
                sync.sync();
                timer.start();
            } else {
                timer.stop();
                sync.reset();
            }
        });
    }

    private static final class SelectionSync {
        private final FXPreviewPanel preview;
        private final Supplier<List<File>> selectedFiles;
        private File lastTarget;
        private long lastStamp;

        SelectionSync(FXPreviewPanel preview, Supplier<List<File>> selectedFiles) {
            this.preview = preview;
            this.selectedFiles = selectedFiles;
        }

        // Combines the modification time and the size of the file, or -1 if it isn't a readable regular file
        private static long stampOf(File file) {
            try {
                BasicFileAttributes attrs = Files.readAttributes(file.toPath(), BasicFileAttributes.class);
                return attrs.isRegularFile() ? attrs.lastModifiedTime().toMillis() * 31L + attrs.size() : -1L;
            } catch (IOException | InvalidPathException e) {
                return -1L;
            }
        }

        // Shows the selected file when exactly one is selected. If that same file changed on disk, the preview is
        // cleared first so it loads the file again
        void sync() {
            List<File> files = selectedFiles.get();
            File target = files != null && files.size() == 1 ? files.get(0) : null;
            long stamp = target == null ? -1L : stampOf(target);
            if (stamp < 0) {
                target = null;
            } else if (target.equals(lastTarget) && stamp != lastStamp) {
                preview.setSelectedFile(null);
            }
            preview.setSelectedFile(target);
            lastTarget = target;
            lastStamp = stamp;
        }

        void reset() {
            lastTarget = null;
            lastStamp = 0L;
            preview.setSelectedFile(null);
        }
    }
}