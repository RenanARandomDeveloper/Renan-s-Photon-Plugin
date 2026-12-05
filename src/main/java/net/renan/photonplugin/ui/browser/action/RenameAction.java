package net.renan.photonplugin.ui.browser.action;

import net.mcreator.ui.MCreator;
import net.mcreator.ui.init.L10N;
import net.renan.photonplugin.ui.browser.BrowserPanel;
import net.renan.photonplugin.ui.browser.MenuToolbars;
import net.renan.photonplugin.ui.browser.conflict.BulkConflictResolver;
import net.renan.photonplugin.ui.browser.conflict.ConflictResolution;
import net.renan.photonplugin.ui.browser.dialogs.MenuDialogs;
import net.renan.photonplugin.ui.browser.fs.FileOps;
import net.renan.photonplugin.ui.browser.naming.FileNameParts;
import net.renan.photonplugin.ui.browser.naming.FileNameRules;
import net.renan.photonplugin.ui.browser.naming.InvalidNameResolver;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

public final class RenameAction {

    private RenameAction() {
    }

    public static JButton buildRenameButtonForBrowser(MCreator mcreator, BrowserPanel browser) {
        return buildRenameButtonForBrowser(mcreator, browser, (from, to) -> {
        });
    }

    public static JButton buildRenameButtonForBrowser(MCreator mcreator, BrowserPanel browser, BiConsumer<File, File> onRenamed) {
        return MenuToolbars.actionButton("plugin.photon.resourcemenu.rename.file", "16px_photon.rename", () -> {
            List<File> items = new ArrayList<>(browser.getSelectedFiles());
            items.addAll(browser.getSelectedFolders());
            if (items.isEmpty()) {
                MenuDialogs.nothingSelected(mcreator);
                return;
            }

            Batch batch = new Batch(mcreator, browser, items.size());
            batch.run(() -> {
                for (File item : items) {
                    if (batch.cancelled) break;
                    if (!item.exists()) continue; // already renamed along with a companion file
                    String progress = batch.progress();
                    if (item.isDirectory()) {
                        renameFolder(batch, browser, item, progress, onRenamed);
                        continue;
                    }
                    RenameOutcome outcome = promptAndRenameFile(mcreator, item, progress, batch.names, batch.conflicts);
                    batch.cancelled = outcome.isCancelled();
                    if (outcome.isRenamed()) {
                        onRenamed.accept(item, outcome.dest());
                        batch.files++;
                    }
                }
            }, () -> batch.report(batch.summary("plugin.photon.resourcemenu.action.renamed")
                    + BulkConflictResolver.autoRenameNotice(batch.conflicts), null, !batch.cancelled));
        });
    }

    public static RenameOutcome promptAndRenameFile(Component parent, File item, String progress,
                                                    InvalidNameResolver nameResolver, BulkConflictResolver resolver) {
        FileNameParts parts = FileNameParts.of(item);
        String extension = FileNameRules.canonicalExtension(parts.extension());
        String newName = MenuDialogs.ask(parent, progress + "  " + L10N.t("plugin.photon.resourcemenu.rename.input.message.file", extension)
                + "\n" + L10N.t("plugin.photon.resourcemenu.rename.current.name") + ": " + item.getName(), parts.baseName());
        if (newName == null) return RenameOutcome.cancelled();
        if (newName.isEmpty()) {
            MenuDialogs.error(parent, progress + " " + L10N.t("plugin.photon.resourcemenu.rename.empty.name.error"));
            return RenameOutcome.skipped();
        }
        newName = nameResolver.resolveFor(parent, FileNameRules.withoutExtension(newName, parts.extension()), parts.extension(), progress);
        if (newName == null) return RenameOutcome.skipped();

        File dest = new File(item.getParentFile(), newName + extension);
        if (FileOps.isSamePathExact(dest, item)) return RenameOutcome.skipped();
        if (!FileOps.isSamePathIgnoreCase(dest, item)) {
            ConflictResolution resolution = resolver.resolve(parent, dest);
            if (resolution.action() == ConflictResolution.Action.CANCEL) return RenameOutcome.cancelled();
            if (resolution.action() == ConflictResolution.Action.SKIP) return RenameOutcome.skipped();
            dest = resolution.targetFile();
        }
        if (FileOps.replaceMove(item, dest)) return RenameOutcome.renamed(dest);
        MenuDialogs.error(parent, progress + " " + L10N.t("plugin.photon.resourcemenu.rename.error") + "\n" + item.getName());
        return RenameOutcome.skipped();
    }

    private static void renameFolder(Batch batch, BrowserPanel browser, File folder, String progress,
                                     BiConsumer<File, File> onRenamed) {
        String currentName = browser.getFolderName(folder);
        String newName = MenuDialogs.ask(batch.parent, progress + "  " + L10N.t("plugin.photon.resourcemenu.rename.input.message")
                + "\n" + L10N.t("plugin.photon.resourcemenu.rename.current.name") + ": " + currentName, currentName);
        if (newName == null) {
            batch.cancelled = true;
            return;
        }
        if (newName.isEmpty()) {
            MenuDialogs.error(batch.parent, progress + " " + L10N.t("plugin.photon.resourcemenu.rename.empty.name.error"));
            return;
        }
        newName = batch.names.resolve(batch.parent, newName, progress, false);
        if (newName == null) return;

        File dest = new File(folder.getParentFile(), newName);
        if (FileOps.isSamePathExact(dest, folder)) return;
        if (!FileOps.isSamePathIgnoreCase(dest, folder)) {
            dest = batch.resolve(dest);
            if (dest == null) return;
        }
        if (FileOps.replaceMove(folder, dest)) {
            onRenamed.accept(folder, dest);
            batch.folders++;
        } else {
            MenuDialogs.error(batch.parent, progress + " " + L10N.t("plugin.photon.resourcemenu.rename.error") + "\n" + currentName);
        }
    }

    public enum Status {RENAMED, SKIPPED, CANCELLED}

    public record RenameOutcome(Status status, File dest) {

        static RenameOutcome renamed(File dest) {
            return new RenameOutcome(Status.RENAMED, dest);
        }

        static RenameOutcome skipped() {
            return new RenameOutcome(Status.SKIPPED, null);
        }

        static RenameOutcome cancelled() {
            return new RenameOutcome(Status.CANCELLED, null);
        }

        public boolean isRenamed() {
            return status == Status.RENAMED;
        }

        public boolean isCancelled() {
            return status == Status.CANCELLED;
        }
    }
}
