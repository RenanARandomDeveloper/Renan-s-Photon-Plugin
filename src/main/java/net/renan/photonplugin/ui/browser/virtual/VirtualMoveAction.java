package net.renan.photonplugin.ui.browser.virtual;

import net.mcreator.ui.MCreator;
import net.renan.photonplugin.ui.browser.MenuMessages;
import net.renan.photonplugin.ui.browser.MenuToolbars;
import net.renan.photonplugin.ui.browser.action.FolderPicker;
import net.renan.photonplugin.ui.browser.action.FolderPicker.FolderPickerNode;
import net.renan.photonplugin.ui.browser.conflict.BulkConflictResolver;
import net.renan.photonplugin.ui.browser.dialogs.MenuDialogs;

import javax.swing.*;
import javax.swing.tree.DefaultMutableTreeNode;
import java.io.File;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class VirtualMoveAction {

    private VirtualMoveAction() {
    }

    public static JButton build(MCreator mcreator, VirtualBrowserPanel browser) {
        VirtualFolderStore store = browser.getStore();
        return MenuToolbars.actionButton("plugin.photon.resourcemenu.move.files", "16px_photon.move", () -> {
            List<File> files = browser.getSelectedFiles();
            List<File> folders = browser.getSelectedVirtualFolders();
            if (!MenuDialogs.requireSelection(mcreator, files, folders)) return;

            File rootDir = browser.getRootDir();
            DefaultMutableTreeNode rootNode = new DefaultMutableTreeNode(new FolderPickerNode(rootDir, rootDir.getName()));
            addFolderNodes(rootNode, null, store, new HashSet<>(folders));
            File destDir = FolderPicker.showFolderPickerDialog(mcreator, rootNode, rootDir);
            if (destDir == null) {
                MenuDialogs.canceled(mcreator);
                return;
            }

            BulkConflictResolver resolver = new BulkConflictResolver(files.size());
            int movedFiles;
            int movedFolders;
            browser.beginInternalMutation();
            try {
                movedFiles = browser.performMove(files, destDir, resolver);
                movedFolders = browser.performMove(folders, destDir, resolver);
                if (movedFiles + movedFolders > 0) browser.refresh();
            } finally {
                browser.endInternalMutation();
            }

            if (movedFiles + movedFolders > 0) {
                MenuDialogs.info(mcreator, MenuMessages.into(
                        MenuMessages.summary(movedFiles, movedFolders, "plugin.photon.resourcemenu.action.moved"),
                        browser.getFolderName(destDir)) + BulkConflictResolver.autoRenameNotice(resolver));
            } else {
                MenuDialogs.canceled(mcreator);
            }
        });
    }

    private static void addFolderNodes(DefaultMutableTreeNode parentNode, File parentVirtualDir, VirtualFolderStore store, Set<File> excluded) {
        for (File dir : store.listVirtualDirs(parentVirtualDir)) {
            if (excluded.contains(dir)) continue;
            DefaultMutableTreeNode node = new DefaultMutableTreeNode(
                    new FolderPickerNode(dir, VirtualFolderStore.lastSegmentOf(store.virtualDirName(dir))));
            parentNode.add(node);
            addFolderNodes(node, dir, store, excluded);
        }
    }
}
