package net.renan.photonplugin.ui.browser.virtual;

import net.mcreator.ui.MCreator;
import net.mcreator.ui.init.L10N;
import net.renan.photonplugin.ui.browser.MenuToolbars;
import net.renan.photonplugin.ui.browser.dialogs.MenuDialogs;
import net.renan.photonplugin.ui.browser.naming.InvalidNameResolver;

import javax.swing.*;

public final class VirtualCreateFolderAction {

    private VirtualCreateFolderAction() {
    }

    public static JButton build(MCreator mcreator, VirtualBrowserPanel browser) {
        VirtualFolderStore store = browser.getStore();
        return MenuToolbars.actionButton("plugin.photon.resourcemenu.create.folder", "16px_photon.create_folder", () -> {
            String parentPath = store.pathOf(browser.getCurrentDir());
            InvalidNameResolver nameResolver = new InvalidNameResolver(1);
            while (true) {
                String name = JOptionPane.showInputDialog(mcreator, L10N.t("plugin.photon.resourcemenu.folder.name.message"),
                        L10N.t("plugin.photon.resourcemenu.folder.create.title"), JOptionPane.QUESTION_MESSAGE);
                if (name == null || name.trim().isEmpty()) return;

                name = nameResolver.resolve(mcreator, name.trim(), false);
                if (name == null) continue;
                name = VirtualFolderStore.sanitizeSegmentName(name);
                if (name.isEmpty()) continue;
                String fullPath = VirtualFolderStore.childPath(parentPath, name);
                if (store.folderExists(fullPath)) {
                    MenuDialogs.warning(mcreator, L10N.t("plugin.photon.resourcemenu.folder.already.exists"));
                    continue;
                }
                store.createFolder(fullPath);
                browser.refresh();
                return;
            }
        });
    }
}
