package net.renan.photonplugin.ui.browser.virtual;

import net.mcreator.ui.MCreator;
import net.mcreator.ui.init.L10N;
import net.renan.photonplugin.io.PhotonLog;
import net.renan.photonplugin.ui.browser.action.Batch;
import net.renan.photonplugin.ui.browser.action.DeleteAction;
import net.renan.photonplugin.ui.browser.action.DeleteAction.Decision;
import net.renan.photonplugin.ui.browser.action.DeleteAction.FolderAction;
import net.renan.photonplugin.ui.browser.component.EdtSupport;
import net.renan.photonplugin.ui.browser.dialogs.MenuDialogs;
import net.renan.photonplugin.ui.browser.dialogs.UsagesResultDialog;
import net.renan.photonplugin.ui.browser.dialogs.UsagesResultDialog.UsageGroup;

import javax.swing.*;
import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

public final class VirtualDeleteAction {

    private VirtualDeleteAction() {
    }

    public static JButton build(MCreator mcreator, VirtualBrowserPanel browser) {
        return DeleteAction.buildDeleteButton(browser, () -> deleteSelected(mcreator, browser));
    }

    private static void deleteSelected(MCreator mcreator, VirtualBrowserPanel browser) {
        List<File> files = browser.getSelectedFiles();
        List<File> folders = browser.getSelectedVirtualFolders();
        VirtualFolderStore store = browser.getStore();
        DeleteAction.Plan plan = DeleteAction.plan(mcreator, browser, files, folders,
                store::getAllFilesInSubtree, store::hasDescendantFolders);
        if (plan == null) return;

        // Files that will actually be removed from disk (a folder only takes its files with it on DELETE_ALL)
        List<File> doomed = new ArrayList<>();
        if (plan.deleteFiles()) doomed.addAll(files);
        for (Decision decision : plan.decisions())
            if (decision.action() == FolderAction.DELETE_ALL) doomed.addAll(decision.contents());
        if (doomed.isEmpty()) {
            execute(mcreator, browser, plan, files, folders);
            return;
        }

        // Stays null if the search fails, and then the user has to decide without knowing what uses the files
        AtomicReference<List<UsageGroup>> used = new AtomicReference<>();
        EdtSupport.runFileTaskInBackground(mcreator, () -> used.set(findUsages(mcreator, browser.getProfile(), doomed)), () -> {
            if (!confirmDeletion(mcreator, used.get())) {
                MenuDialogs.canceled(mcreator);
                return;
            }
            execute(mcreator, browser, plan, files, folders);
        });
    }

    // Only the effects that something uses come back, or null if the search failed
    private static List<UsageGroup> findUsages(MCreator mcreator, VirtualResourceProfile profile, List<File> targets) {
        try {
            return profile.usages().find(mcreator, List.copyOf(new LinkedHashSet<>(targets))).stream()
                    .filter(group -> !group.usedBy().isEmpty()).toList();
        } catch (RuntimeException e) {
            PhotonLog.error("Failed to search usages before deleting", e);
            return null;
        }
    }

    private static boolean confirmDeletion(MCreator mcreator, List<UsageGroup> used) {
        if (used == null) {
            return MenuDialogs.confirmWarning(mcreator, L10N.t("plugin.photon.resourcemenu.delete.used.unknown")) == JOptionPane.YES_OPTION;
        }
        return used.isEmpty() || UsagesResultDialog.confirm(mcreator,
                L10N.t("plugin.photon.resourcemenu.delete.used.title"),
                L10N.t("plugin.photon.resourcemenu.delete.used.message"),
                L10N.t("plugin.photon.resourcemenu.delete.used.confirm"), used);
    }

    private static void execute(MCreator mcreator, VirtualBrowserPanel browser, DeleteAction.Plan plan,
                                List<File> files, List<File> folders) {
        VirtualFolderStore store = browser.getStore();
        VirtualResourceProfile profile = browser.getProfile();
        Batch batch = new Batch(mcreator, browser, files.size() + folders.size());
        Consumer<List<File>> forget = deleted -> {
            if (deleted.isEmpty()) return;
            store.removeFiles(deleted);
            profile.entriesRemoved(mcreator.getWorkspace().getWorkspaceFolder(), deleted);
        };
        batch.run(() -> {
            if (plan.deleteFiles()) {
                List<File> deleted = deleteAll(files, file -> batch.failed.add(file.getName()));
                batch.files += deleted.size();
                forget.accept(deleted);
            }
            for (Decision decision : plan.decisions()) {
                if (decision.action() != FolderAction.DELETE_ALL) {
                    store.deleteFolder(decision.folder());
                    batch.folders++;
                    continue;
                }
                List<File> deleted = deleteAll(decision.contents(), file -> {
                });
                forget.accept(deleted);
                if (deleted.size() == decision.contents().size()) {
                    store.deleteFolderAndFiles(decision.folder());
                    batch.folders++;
                } else {
                    MenuDialogs.error(mcreator, L10N.t("plugin.photon.resourcemenu.folder.delete.error")
                            + "\n" + browser.getFolderName(decision.folder()));
                }
            }
        }, () -> DeleteAction.report(batch, !plan.cancelled()));
    }

    private static List<File> deleteAll(List<File> targets, Consumer<File> onFailure) {
        List<File> deleted = new ArrayList<>();
        for (File file : targets) {
            if (file.delete()) deleted.add(file);
            else onFailure.accept(file);
        }
        return deleted;
    }
}