package net.renan.photonplugin.ui.browser.action;

import net.mcreator.ui.MCreator;
import net.mcreator.ui.init.L10N;
import net.renan.photonplugin.ui.browser.BrowserPanel;
import net.renan.photonplugin.ui.browser.MenuMessages;
import net.renan.photonplugin.ui.browser.MenuToolbars;
import net.renan.photonplugin.ui.browser.conflict.BulkConflictResolver;
import net.renan.photonplugin.ui.browser.dialogs.MenuDialogs;
import net.renan.photonplugin.ui.browser.fs.FileOps;

import javax.swing.*;
import java.io.File;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public final class MoveAction {

    private MoveAction() {
    }

    public static JButton buildMoveButtonForBrowser(MCreator mcreator, BrowserPanel browser, Supplier<File> targetDirGetter) {
        return buildMoveButtonForBrowser(mcreator, browser, targetDirGetter, (from, to) -> {
        }, false);
    }

    public static JButton buildMoveButtonForBrowser(MCreator mcreator, BrowserPanel browser, Supplier<File> targetDirGetter,
                                                    BiConsumer<File, File> onMoved, boolean noticeWhenUnchanged) {
        return MenuToolbars.actionButton("plugin.photon.resourcemenu.move.files", "16px_photon.move", () -> {
            List<File> files = browser.getSelectedFiles();
            List<File> folders = browser.getSelectedFolders();
            if (!MenuDialogs.requireSelection(mcreator, files, folders)) return;
            List<File> items = chooseItems(mcreator, files, folders);
            if (items == null) return;

            File baseDir = targetDirGetter.get();
            if (!baseDir.exists()) {
                MenuDialogs.error(mcreator, L10N.t("plugin.photon.resourcemenu.move.no.base.dir"));
                return;
            }
            Set<String> excluded = items.stream().map(File::getAbsolutePath).collect(Collectors.toSet());
            File destDir = FolderPicker.showFolderPickerDialog(mcreator, baseDir, baseDir.getName(), excluded);
            if (destDir == null) {
                MenuDialogs.canceled(mcreator);
                return;
            }
            if (!destDir.exists()) destDir.mkdirs();

            Batch batch = new Batch(mcreator, browser, items.size(),
                    new BulkConflictResolver(BulkConflictResolver.countConflicts(items, destDir)));
            batch.run(() -> {
                for (File item : items) {
                    if (batch.cancelled) break;
                    if (!item.exists()) continue; // already moved along with a companion file
                    boolean directory = item.isDirectory();
                    File dest = new File(destDir, item.getName());
                    if (FileOps.isSamePathExact(dest, item)) {
                        batch.unchanged++;
                        continue;
                    }
                    if (dest.exists() && !FileOps.isSamePathIgnoreCase(dest, item)) {
                        dest = batch.resolve(dest);
                        if (dest == null) continue;
                    }
                    if (!FileOps.replaceMove(item, dest)) {
                        batch.failed.add(item.getName());
                        continue;
                    }
                    onMoved.accept(item, dest);
                    if (directory) batch.folders++;
                    else batch.files++;
                }
            }, () -> {
                String failures = MenuMessages.buildFailureSummary(batch.failed);
                batch.report(MenuMessages.into(batch.summary("plugin.photon.resourcemenu.action.moved"), browser.getFolderName(destDir))
                                + BulkConflictResolver.autoRenameNotice(batch.conflicts) + failures,
                        failures.trim(), !batch.cancelled && (noticeWhenUnchanged || batch.unchanged == 0));
            });
        });
    }

    private static List<File> chooseItems(MCreator mcreator, List<File> files, List<File> folders) {
        if (files.isEmpty() || folders.isEmpty()) return files.isEmpty() ? folders : files;
        Object[] options = {
                L10N.t("plugin.photon.resourcemenu.move.type.files") + " (" + files.size() + ")",
                L10N.t("plugin.photon.resourcemenu.move.type.folders") + " (" + folders.size() + ")",
                L10N.t("plugin.photon.resourcemenu.move.type.both")
        };
        int choice = JOptionPane.showOptionDialog(mcreator, L10N.t("plugin.photon.resourcemenu.move.type.question"),
                L10N.t("plugin.photon.resourcemenu.move.target.title"),
                JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, options, options[0]);
        return switch (choice) {
            case JOptionPane.CLOSED_OPTION -> null;
            case 0 -> files;
            case 1 -> folders;
            default -> Stream.concat(files.stream(), folders.stream()).toList();
        };
    }
}
