package net.renan.photonplugin.ui.browser.virtual;

import net.mcreator.ui.MCreator;
import net.mcreator.ui.init.L10N;
import net.renan.photonplugin.ui.browser.MenuToolbars;
import net.renan.photonplugin.ui.browser.action.Batch;
import net.renan.photonplugin.ui.browser.action.CloneAction;
import net.renan.photonplugin.ui.browser.component.EdtSupport;
import net.renan.photonplugin.ui.browser.conflict.BulkConflictResolver;
import net.renan.photonplugin.ui.browser.dialogs.MenuDialogs;
import net.renan.photonplugin.ui.browser.fs.FileOps;
import net.renan.photonplugin.ui.browser.naming.FileNameParts;
import net.renan.photonplugin.ui.browser.naming.FileNameRules;
import net.renan.photonplugin.ui.browser.naming.InvalidNameResolver;

import javax.swing.*;
import java.io.File;
import java.util.*;

public final class VirtualCloneAction {

    private VirtualCloneAction() {
    }

    public static JButton build(MCreator mcreator, VirtualBrowserPanel browser) {
        VirtualFolderStore store = browser.getStore();
        VirtualResourceProfile profile = browser.getProfile();
        return MenuToolbars.actionButton("plugin.photon.resourcemenu.clone.element", "16px_photon.clone", () -> {
            List<File> files = browser.getSelectedFiles();
            List<File> folders = browser.getSelectedVirtualFolders();
            if (!MenuDialogs.requireSelection(mcreator, files, folders)) return;

            File rootDir = browser.getRootDir();
            if (!rootDir.exists()) rootDir.mkdirs();
            File currentDir = browser.getCurrentDir();
            List<FolderSnapshot> snapshots = folders.stream().map(folder -> FolderSnapshot.of(store, folder)).toList();
            Batch batch = new Batch(mcreator, browser, files.size() + folders.size());
            batch.run(() -> {
                List<File> cloned = CloneAction.cloneFiles(batch, files, rootDir, CloneAction.Options.DEFAULT);
                if (!cloned.isEmpty()) {
                    EdtSupport.onEdtVoid(() -> {
                        store.assignIfVirtual(cloned, currentDir);
                        profile.entriesAdded(mcreator.getWorkspace().getWorkspaceFolder(), cloned);
                    });
                }
                for (FolderSnapshot snapshot : snapshots) {
                    if (batch.cancelled) break;
                    String progress = batch.progress();
                    String name = promptUniqueFolderName(mcreator, store, snapshot, progress, batch.names);
                    if (name == null) {
                        batch.cancelled = true;
                        break;
                    }
                    SubtreeClone clone = cloneSubtree(batch, rootDir, snapshot.subtree(), progress);
                    if (clone.failed() && clone.files().isEmpty()) continue;
                    String newRootPath = VirtualFolderStore.childPath(snapshot.parentPath(), name);
                    EdtSupport.onEdtVoid(() -> {
                        recreateSubtree(store, newRootPath, clone.byRelative());
                        if (!clone.files().isEmpty())
                            profile.entriesAdded(mcreator.getWorkspace().getWorkspaceFolder(), clone.files());
                    });
                    if (!clone.failed()) batch.folders++;
                }
            }, () -> batch.report(batch.summary("plugin.photon.resourcemenu.action.cloned")
                    + BulkConflictResolver.autoRenameNotice(batch.conflicts), null, !batch.cancelled));
        });
    }

    private static SubtreeClone cloneSubtree(Batch batch, File rootDir, Map<String, List<File>> subtree, String progress) {
        Map<String, List<File>> byRelative = new LinkedHashMap<>();
        List<File> all = new ArrayList<>();
        for (Map.Entry<String, List<File>> branch : subtree.entrySet()) {
            List<File> cloned = new ArrayList<>();
            byRelative.put(branch.getKey(), cloned);
            for (File file : branch.getValue()) {
                FileNameParts parts = FileNameParts.of(file);
                File target = uniqueClonePath(rootDir, parts.baseName(), FileNameRules.canonicalExtension(parts.extension()));
                try {
                    FileOps.copyReplacing(file, target);
                    cloned.add(target);
                    all.add(target);
                } catch (Exception ex) {
                    batch.alert(progress, "Failed to clone file " + file.getAbsolutePath() + " to " + target.getAbsolutePath(), ex);
                    return new SubtreeClone(byRelative, all, true);
                }
            }
        }
        return new SubtreeClone(byRelative, all, false);
    }

    private static void recreateSubtree(VirtualFolderStore store, String rootPath, Map<String, List<File>> clonedByRelative) {
        clonedByRelative.entrySet().stream()
                .sorted(Comparator.comparingInt(entry -> depthOf(entry.getKey())))
                .forEach(entry -> {
                    String fullPath = entry.getKey().isEmpty() ? rootPath : VirtualFolderStore.childPath(rootPath, entry.getKey());
                    store.createFolder(fullPath);
                    if (!entry.getValue().isEmpty())
                        store.assignToVirtualDir(entry.getValue(), store.virtualDirRef(fullPath));
                });
    }

    private static int depthOf(String relativePath) {
        return relativePath.isEmpty() ? 0 : (int) relativePath.chars().filter(c -> c == VirtualFolderStore.SEP.charAt(0)).count() + 1;
    }

    private static String promptUniqueFolderName(MCreator mcreator, VirtualFolderStore store, FolderSnapshot snapshot,
                                                 String progress, InvalidNameResolver nameResolver) {
        while (true) {
            String name = CloneAction.promptCloneFolderName(mcreator, snapshot.name(), progress, nameResolver);
            if (name == null) return null;
            name = VirtualFolderStore.sanitizeSegmentName(name);
            if (name.isEmpty()) continue;
            if (store.folderExists(VirtualFolderStore.childPath(snapshot.parentPath(), name))) {
                MenuDialogs.warning(mcreator, progress + " " + L10N.t("plugin.photon.resourcemenu.folder.already.exists"));
                continue;
            }
            return name;
        }
    }

    private static File uniqueClonePath(File dir, String baseName, String extension) {
        File candidate = new File(dir, baseName + "_copy" + extension);
        for (int counter = 2; candidate.exists(); counter++) {
            candidate = new File(dir, baseName + "_copy" + counter + extension);
        }
        return candidate;
    }

    private record FolderSnapshot(String parentPath, String name, Map<String, List<File>> subtree) {

        static FolderSnapshot of(VirtualFolderStore store, File dir) {
            String fullPath = store.virtualDirName(dir);
            return new FolderSnapshot(VirtualFolderStore.parentOf(fullPath), VirtualFolderStore.lastSegmentOf(fullPath),
                    store.snapshotSubtree(dir));
        }
    }

    private record SubtreeClone(Map<String, List<File>> byRelative, List<File> files, boolean failed) {
    }
}
