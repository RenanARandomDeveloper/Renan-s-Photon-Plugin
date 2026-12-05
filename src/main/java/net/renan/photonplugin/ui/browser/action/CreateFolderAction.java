package net.renan.photonplugin.ui.browser.action;

import net.mcreator.ui.MCreator;
import net.mcreator.ui.init.L10N;
import net.renan.photonplugin.ui.browser.BrowserPanel;
import net.renan.photonplugin.ui.browser.MenuToolbars;
import net.renan.photonplugin.ui.browser.dialogs.MenuDialogs;
import net.renan.photonplugin.ui.browser.naming.InvalidNameResolver;

import javax.swing.*;
import java.io.File;

public final class CreateFolderAction {

    private CreateFolderAction() {
    }

    public static JButton buildCreateFolderButtonForBrowser(MCreator mcreator, BrowserPanel browser) {
        return MenuToolbars.actionButton("plugin.photon.resourcemenu.create.folder", "16px_photon.create_folder", () -> {
            browser.beginInternalMutation();
            try {
                createFolder(mcreator, browser);
            } finally {
                browser.endInternalMutation();
            }
        });
    }

    private static void createFolder(MCreator mcreator, BrowserPanel browser) {
        File targetDir = browser.getCurrentDir();
        if (!targetDir.exists() && !targetDir.mkdirs()) {
            MenuDialogs.error(mcreator, L10N.t("plugin.photon.resourcemenu.folder.create.error"));
            return;
        }
        String name = MenuDialogs.ask(mcreator, L10N.t("plugin.photon.resourcemenu.folder.name"), null);
        if (name == null || name.isEmpty()) return;
        name = new InvalidNameResolver(1).resolve(mcreator, name, false);
        if (name == null) return;

        File folder = new File(targetDir, name);
        if (folder.exists()) {
            MenuDialogs.warning(mcreator, L10N.t("plugin.photon.resourcemenu.folder.already.exists"));
        } else if (!folder.mkdirs()) {
            MenuDialogs.error(mcreator, L10N.t("plugin.photon.resourcemenu.folder.create.error"));
        } else {
            browser.refresh();
            MenuDialogs.info(mcreator, "\"" + name + "\" " + L10N.t("plugin.photon.resourcemenu.action.created"));
        }
    }
}
