package net.renan.photonplugin.ui.browser.virtual;

import net.mcreator.ui.MCreator;
import net.mcreator.ui.init.L10N;
import net.renan.photonplugin.io.PhotonLog;
import net.renan.photonplugin.references.ProcedureBlockRenamer;
import net.renan.photonplugin.references.SourceScanner;
import net.renan.photonplugin.ui.browser.MenuToolbars;
import net.renan.photonplugin.ui.browser.action.Batch;
import net.renan.photonplugin.ui.browser.action.RenameAction;
import net.renan.photonplugin.ui.browser.action.RenameAction.RenameOutcome;
import net.renan.photonplugin.ui.browser.conflict.BulkConflictResolver;
import net.renan.photonplugin.ui.browser.dialogs.MenuDialogs;
import net.renan.photonplugin.ui.browser.naming.FileNameParts;
import net.renan.photonplugin.ui.browser.naming.InvalidNameResolver;

import javax.swing.*;
import java.io.File;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class VirtualRenameAction {

    private VirtualRenameAction() {
    }

    public static JButton build(MCreator mcreator, VirtualBrowserPanel browser) {
        VirtualFolderStore store = browser.getStore();
        VirtualResourceProfile profile = browser.getProfile();
        return MenuToolbars.actionButton("plugin.photon.resourcemenu.rename.file", "16px_photon.rename", () -> {
            List<File> files = browser.getSelectedFiles();
            List<File> folders = browser.getSelectedVirtualFolders();
            if (!MenuDialogs.requireSelection(mcreator, files, folders)) return;

            Batch batch = new Batch(mcreator, browser, files.size() + folders.size());
            Map<String, String> renamedKeys = new LinkedHashMap<>();
            batch.run(() -> {
                try {
                    for (File file : files) {
                        if (batch.cancelled) break;
                        RenameOutcome outcome = RenameAction.promptAndRenameFile(mcreator, file, batch.progress(), batch.names, batch.conflicts);
                        batch.cancelled = outcome.isCancelled();
                        if (outcome.isRenamed()) {
                            store.renameFile(file, outcome.dest());
                            profile.entryRenamed(mcreator.getWorkspace().getWorkspaceFolder(), file, outcome.dest());
                            if (profile.fileNameIsCodeKey())
                                renamedKeys.put(FileNameParts.of(file).baseName(), FileNameParts.of(outcome.dest()).baseName());
                            batch.files++;
                        }
                    }
                    for (File folder : folders) {
                        if (batch.cancelled) break;
                        String progress = batch.progress();
                        String fullPath = store.virtualDirName(folder);
                        String currentName = VirtualFolderStore.lastSegmentOf(fullPath);
                        String newName = promptFolderName(mcreator, store, VirtualFolderStore.parentOf(fullPath), currentName, progress, batch.names);
                        if (newName == null) {
                            batch.cancelled = true;
                            break;
                        }
                        if (!newName.equals(currentName) && store.renameFolder(fullPath, newName)) batch.folders++;
                    }
                } finally {
                    updateCodeReferences(mcreator, renamedKeys);
                }
            }, () -> batch.report(batch.summary("plugin.photon.resourcemenu.action.renamed")
                    + BulkConflictResolver.autoRenameNotice(batch.conflicts), null, !batch.cancelled));
        });
    }

    private static void updateCodeReferences(MCreator mcreator, Map<String, String> renamedKeys) {
        if (renamedKeys.isEmpty()) return;
        try {
            int sources = SourceScanner.renameReferences(mcreator, renamedKeys);
            ProcedureBlockRenamer.Result blocks = ProcedureBlockRenamer.rename(mcreator, renamedKeys);
            PhotonLog.info("Updated renamed FX references: %d Java source file(s), %d procedure(s)", sources, blocks.updated());
            if (!blocks.openProcedures().isEmpty())
                MenuDialogs.warning(mcreator, L10N.t("plugin.photon.resourcemenu.rename.procedures.open", String.join(", ", blocks.openProcedures())));
        } catch (RuntimeException e) {
            PhotonLog.error("Failed to update renamed FX references", e);
        }
    }

    static String promptFolderName(MCreator mcreator, VirtualFolderStore store, String parent, String currentName,
                                   String progress, InvalidNameResolver nameResolver) {
        String prefill = currentName;
        while (true) {
            String newName = MenuDialogs.ask(mcreator, progress + "  " + L10N.t("plugin.photon.resourcemenu.rename.input.message") + "\n"
                    + L10N.t("plugin.photon.resourcemenu.rename.current.name") + ": " + currentName, prefill);
            if (newName == null || newName.equals(currentName)) return newName;
            if (newName.isEmpty()) {
                MenuDialogs.error(mcreator, progress + " " + L10N.t("plugin.photon.resourcemenu.rename.empty.name.error"));
                prefill = newName;
                continue;
            }
            newName = nameResolver.resolve(mcreator, newName, progress, false);
            if (newName == null) continue;
            if (newName.equals(currentName)) return newName;
            if (store.folderExists(VirtualFolderStore.childPath(parent, newName))) {
                MenuDialogs.warning(mcreator, progress + " " + L10N.t("plugin.photon.resourcemenu.folder.already.exists"));
                prefill = newName;
                continue;
            }
            return newName;
        }
    }
}