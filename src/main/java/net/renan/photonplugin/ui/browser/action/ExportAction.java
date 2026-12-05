package net.renan.photonplugin.ui.browser.action;

import net.mcreator.ui.MCreator;
import net.mcreator.ui.init.L10N;
import net.renan.photonplugin.io.PhotonLog;
import net.renan.photonplugin.ui.browser.BrowserPanel;
import net.renan.photonplugin.ui.browser.MenuMessages;
import net.renan.photonplugin.ui.browser.MenuToolbars;
import net.renan.photonplugin.ui.browser.conflict.BulkConflictResolver;
import net.renan.photonplugin.ui.browser.dialogs.DirectoryDialogs;
import net.renan.photonplugin.ui.browser.dialogs.MenuDialogs;
import net.renan.photonplugin.ui.browser.fs.FileOps;

import javax.swing.*;
import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

public final class ExportAction {

    private ExportAction() {
    }

    public static JButton buildExportButtonForBrowser(MCreator mcreator, BrowserPanel browser) {
        return buildExportButton(mcreator, browser, new Folders(browser::getSelectedDirectories, File::getName,
                folder -> (batch, dest) -> exportFolder(batch, browser, folder, dest), "Failed to export selected files/folders"));
    }

    public static JButton buildExportButton(MCreator mcreator, BrowserPanel browser, Folders folderSource) {
        return MenuToolbars.actionButton("plugin.photon.resourcemenu.export.files", "16px_photon.export", () -> {
            List<File> files = browser.getSelectedFiles();
            List<File> folders = folderSource.selection().get();
            if (!MenuDialogs.requireSelection(mcreator, files, folders)) return;
            File dest = DirectoryDialogs.chooseDirectory(mcreator);
            if (dest == null) {
                MenuDialogs.canceled(mcreator);
                return;
            }

            int conflicts = BulkConflictResolver.countConflicts(files, dest)
                    + (int) folders.stream().filter(folder -> new File(dest, folderSource.nameOf().apply(folder)).exists()).count();
            Batch batch = new Batch(mcreator, null, 0, new BulkConflictResolver(conflicts));
            List<FolderExport> exports = folders.stream().map(folderSource.prepare()).toList();
            Exception[] failure = new Exception[1];
            batch.run(() -> {
                try {
                    exportFiles(batch, files, dest);
                    for (FolderExport export : exports) {
                        if (batch.cancelled) break;
                        export.run(batch, dest);
                    }
                } catch (Exception ex) {
                    failure[0] = ex;
                }
            }, () -> {
                String exportFailed = L10N.t("plugin.photon.resourcemenu.export.failed");
                if (failure[0] != null) {
                    PhotonLog.error("%s", folderSource.failureLog(), failure[0]);
                    MenuDialogs.error(mcreator, exportFailed + MenuMessages.messageOf(failure[0]));
                    return;
                }
                String failures = MenuMessages.buildFailureSummary(batch.failed);
                batch.report(batch.summary("plugin.photon.resourcemenu.action.exported")
                        + BulkConflictResolver.autoRenameNotice(batch.conflicts) + failures, exportFailed + failures, !batch.cancelled);
            });
        });
    }

    private static void exportFiles(Batch batch, List<File> files, File dest) {
        for (File file : files) {
            if (batch.cancelled) break;
            File target = batch.resolve(new File(dest, file.getName()));
            if (target == null) continue;
            try {
                FileOps.copyReplacing(file, target);
                batch.files++;
            } catch (IOException | RuntimeException ex) {
                PhotonLog.error("Failed to export '%s'", file.getAbsolutePath(), ex);
                batch.failed.add(MenuMessages.failureLine(file.getName(), ex));
            }
        }
    }

    private static void exportFolder(Batch batch, BrowserPanel browser, File folder, File dest) {
        if (FileOps.isInside(dest, folder)) {
            batch.failed.add(folder.getName() + " (destination is inside the exported folder)");
            return;
        }
        File target = new File(dest, folder.getName());
        if (target.exists()) {
            target = batch.resolve(target);
            if (target == null) return;
        }
        if (FileOps.isSameFile(folder, target)) {
            batch.folders++;
            return;
        }
        if (FileOps.isInside(folder, target)) {
            batch.failed.add(folder.getName() + " (destination contains the exported folder)");
            return;
        }
        Boolean recursive = batch.askRecursive(folder, "plugin.photon.resourcemenu.export.folder.has.subfolders", browser.getFolderName(folder));
        if (recursive == null) return;
        copyFolder(batch, folder, target, recursive);
    }

    private static void copyFolder(Batch batch, File folder, File target, boolean recursive) {
        replaceFolder(batch, folder.getName(), "Failed to export folder '" + folder.getAbsolutePath() + "'", target,
                () -> FileOps.copyFolder(folder, target, recursive));
    }

    public static void replaceFolder(Batch batch, String name, String logMessage, File target, FileOps.IoAction fill) {
        try {
            FileOps.replaceDirectory(target, fill);
            batch.folders++;
        } catch (IOException | RuntimeException ex) {
            PhotonLog.error("%s", logMessage, ex);
            batch.failed.add(MenuMessages.failureLine(name, ex));
        }
    }

    @FunctionalInterface
    public interface FolderExport {
        void run(Batch batch, File destDir);
    }

    public record Folders(Supplier<List<File>> selection, Function<File, String> nameOf,
                          Function<File, FolderExport> prepare, String failureLog) {
    }
}