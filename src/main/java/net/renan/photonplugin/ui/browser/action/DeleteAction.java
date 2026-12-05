package net.renan.photonplugin.ui.browser.action;

import net.mcreator.ui.MCreator;
import net.mcreator.ui.init.L10N;
import net.renan.photonplugin.ui.UiUtils;
import net.renan.photonplugin.ui.browser.BrowserPanel;
import net.renan.photonplugin.ui.browser.MenuMessages;
import net.renan.photonplugin.ui.browser.MenuToolbars;
import net.renan.photonplugin.ui.browser.dialogs.MenuDialogs;
import net.renan.photonplugin.ui.browser.fs.FileOps;

import javax.swing.*;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;

public final class DeleteAction {

    private DeleteAction() {
    }

    public static JButton buildDeleteButtonForBrowser(MCreator mcreator, BrowserPanel browser) {
        return buildDeleteButton(browser, () -> deleteSelected(mcreator, browser));
    }

    public static JButton buildDeleteButton(BrowserPanel browser, Runnable action) {
        JButton button = MenuToolbars.createToolbarButton(L10N.t("plugin.photon.resourcemenu.delete.files"), "16px_photon.delete");
        button.addActionListener(e -> action.run());
        InputMap inputMap = browser.getGrid().getInputMap(JComponent.WHEN_FOCUSED);
        inputMap.put(KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0), "photon.deleteSelected");
        inputMap.put(KeyStroke.getKeyStroke(KeyEvent.VK_BACK_SPACE, UiUtils.shortcutMask()), "photon.deleteSelected");
        browser.getGrid().getActionMap().put("photon.deleteSelected", UiUtils.action(action));
        return button;
    }

    // Confirmation flow shared by real and virtual panels. contentsOf returns a folder's contents
    // (or null to skip it); hasSubfolders keeps a folder that only has subfolders from being treated as "empty".
    //
    // Returns null when there's nothing to do (nothing selected, cancelled before any decision, or everything skipped).
    // If the user cancels midway, the Plan comes back with cancelled=true and the decisions made so far.
    public static Plan plan(MCreator mcreator, BrowserPanel browser, List<File> files, List<File> folders,
                            Function<File, List<File>> contentsOf, Predicate<File> hasSubfolders) {
        if (!MenuDialogs.requireSelection(mcreator, files, folders)) return null;

        boolean cancelAll = false;
        boolean deleteFiles = false;
        if (!files.isEmpty()) {
            int choice = MenuDialogs.confirmWarning(mcreator, MenuMessages.buildDeleteConfirmationMessage(browser, files, folders));
            cancelAll = isCancel(choice);
            deleteFiles = choice == JOptionPane.YES_OPTION;
        }

        List<Decision> decisions = new ArrayList<>();
        for (int i = 0; i < folders.size() && !cancelAll; i++) {
            File folder = folders.get(i);
            List<File> contents = contentsOf.apply(folder);
            if (contents == null) continue;
            String name = browser.getFolderName(folder);
            if (contents.isEmpty() && !hasSubfolders.test(folder)) {
                int choice = MenuDialogs.confirmWarning(mcreator, L10N.t("plugin.photon.resourcemenu.delete.folder.empty.confirm", name));
                cancelAll = isCancel(choice);
                if (choice == JOptionPane.YES_OPTION)
                    decisions.add(new Decision(folder, FolderAction.DELETE_EMPTY, contents));
                continue;
            }
            switch (askFolderChoice(mcreator, name, i, folders.size(), contents)) {
                case MOVE_CONTENTS -> decisions.add(new Decision(folder, FolderAction.MOVE_CONTENTS, contents));
                case DELETE_ALL -> decisions.add(new Decision(folder, FolderAction.DELETE_ALL, contents));
                case CANCEL -> cancelAll = true;
                case SKIP -> {
                }
            }
        }

        if (!deleteFiles && decisions.isEmpty()) {
            if (!cancelAll) MenuDialogs.canceled(mcreator);
            return null;
        }
        return new Plan(cancelAll, deleteFiles, decisions);
    }

    private static boolean isCancel(int choice) {
        return choice == JOptionPane.CANCEL_OPTION || choice == JOptionPane.CLOSED_OPTION;
    }

    private static Choice askFolderChoice(Component parent, String folderName, int index, int count, List<File> contents) {
        boolean hasSkip = count > 1;
        String cancel = L10N.t("plugin.photon.resourcemenu.delete.folder.option.cancel");
        Object[] options = hasSkip
                ? new Object[]{L10N.t("plugin.photon.resourcemenu.delete.folder.option.move.contents"),
                L10N.t("plugin.photon.resourcemenu.delete.folder.option.delete.all"),
                L10N.t("plugin.photon.resourcemenu.delete.folder.option.skip"), cancel}
                : new Object[]{L10N.t("plugin.photon.resourcemenu.delete.folder.option.move.contents"),
                L10N.t("plugin.photon.resourcemenu.delete.folder.option.delete.all"), cancel};
        int cancelIndex = options.length - 1;
        String prefix = hasSkip ? "(" + (index + 1) + " / " + count + ")  " : "";

        int answer = JOptionPane.showOptionDialog(parent,
                MenuMessages.buildFolderContentsPreviewMessage(prefix, folderName, contents),
                L10N.t("plugin.photon.resourcemenu.operation.warning"),
                JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, options, options[cancelIndex]);
        if (answer == JOptionPane.CLOSED_OPTION || answer == cancelIndex) return Choice.CANCEL;
        return answer < 2 ? Choice.values()[answer] : Choice.SKIP;
    }

    public static void deleteSelected(MCreator mcreator, BrowserPanel browser) {
        List<File> files = browser.getSelectedFiles();
        List<File> folders = browser.getSelectedDirectories();
        Plan plan = plan(mcreator, browser, files, folders, folder -> {
            if (!folder.isDirectory()) return null;
            File[] contents = FileOps.listWithoutSystemJunk(folder);
            return contents == null ? List.of() : Arrays.asList(contents);
        }, folder -> false);
        if (plan == null) return;

        Batch batch = new Batch(mcreator, browser, files.size() + folders.size());
        batch.run(() -> {
            if (plan.deleteFiles()) {
                for (File file : files) {
                    if (file.delete()) batch.files++;
                    else batch.failed.add(file.getName());
                }
            }
            plan.decisions().forEach(decision -> apply(batch, browser, decision));
        }, () -> report(batch, !plan.cancelled()));
    }

    public static void report(Batch batch, boolean canceledNotice) {
        String failures = MenuMessages.buildFailureSummary(batch.failed);
        batch.report(batch.summary("plugin.photon.resourcemenu.action.deleted") + failures, failures.trim(), canceledNotice);
    }

    private static void apply(Batch batch, BrowserPanel browser, Decision decision) {
        File folder = decision.folder();
        switch (decision.action()) {
            case DELETE_EMPTY -> {
                FileOps.deleteSystemJunk(folder);
                if (folder.delete()) batch.folders++;
                else batch.failed.add(browser.getFolderName(folder));
            }
            case MOVE_CONTENTS -> {
                int failures = 0;
                for (File child : decision.contents()) {
                    File dest = new File(folder.getParentFile(), child.getName());
                    if (dest.exists() || !FileOps.moveFileOrDirectory(child, dest)) failures++;
                }
                if (failures > 0) {
                    MenuDialogs.warning(batch.parent, L10N.t("plugin.photon.resourcemenu.delete.move.contents.partial.fail",
                            failures, browser.getFolderName(folder)));
                }
                File[] remaining = FileOps.listWithoutSystemJunk(folder);
                if (remaining == null || remaining.length == 0) {
                    FileOps.deleteSystemJunk(folder);
                    if (folder.delete()) batch.folders++;
                }
            }
            case DELETE_ALL -> {
                if (FileOps.deleteRecursively(folder)) batch.folders++;
                else MenuDialogs.error(batch.parent, L10N.t("plugin.photon.resourcemenu.folder.delete.error")
                        + "\n" + browser.getFolderName(folder));
            }
        }
    }

    public enum FolderAction {DELETE_EMPTY, MOVE_CONTENTS, DELETE_ALL}

    private enum Choice {MOVE_CONTENTS, DELETE_ALL, SKIP, CANCEL}

    public record Decision(File folder, FolderAction action, List<File> contents) {
    }

    public record Plan(boolean cancelled, boolean deleteFiles, List<Decision> decisions) {
    }
}