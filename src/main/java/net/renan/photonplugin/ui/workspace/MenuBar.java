package net.renan.photonplugin.ui.workspace;

import net.mcreator.ui.MCreator;
import net.mcreator.ui.MainMenuBar;
import net.mcreator.ui.init.L10N;
import net.renan.photonplugin.io.PhotonLog;
import net.renan.photonplugin.preferences.PhotonSettings;
import net.renan.photonplugin.ui.workspace.dialogs.AboutDialog;
import net.renan.photonplugin.ui.workspace.dialogs.BackupMenuDialog;
import net.renan.photonplugin.ui.workspace.dialogs.SettingsDialog;
import net.renan.photonplugin.ui.workspace.util.IconUtils;

import javax.swing.*;
import java.util.Arrays;
import java.util.stream.IntStream;


public final class MenuBar {
    private static final String MENU_NAME = "PhotonPluginMenu";
    private static final String BACKUP_ITEM = "PhotonBackupItem";

    private MenuBar() {
    }

    public static void install(MCreator mcreator, String... apiLines) {
        onEdt(() -> {
            JMenuBar menuBar = mcreator.getMainMenuBar();
            if (menuBar == null) {
                PhotonLog.warn("Could not find MCreator's menu bar, Photon Menu was not added.");
                return;
            }
            remove(menuBar);
            menuBar.add(buildMenu(mcreator, apiLines), Math.max(0, menuBar.getMenuCount() - 1)); // before the last menu
            refresh(menuBar);
            PhotonLog.info("Photon Menu added to the workspace toolbar.");
        });
    }

    public static void uninstall(MCreator mcreator) {
        onEdt(() -> {
            JMenuBar menuBar = mcreator.getMainMenuBar();
            if (menuBar != null && remove(menuBar)) {
                refresh(menuBar);
                PhotonLog.info("Photon Menu removed from the workspace toolbar.");
            }
        });
    }

    public static void updateVisibility(MCreator mcreator) {
        onEdt(() -> {
            JMenuBar menuBar = mcreator.getMainMenuBar();
            JMenu menu = menuBar == null ? null : find(menuBar);
            if (menu != null) {
                applyVisibility(menu, PhotonSettings.of(mcreator.getWorkspaceFolder()));
            }
        });
    }

    private static void onEdt(Runnable action) {
        if (SwingUtilities.isEventDispatchThread()) {
            action.run();
        } else {
            SwingUtilities.invokeLater(action);
        }
    }

    private static JMenu find(JMenuBar menuBar) {
        return IntStream.range(0, menuBar.getMenuCount()).mapToObj(menuBar::getMenu)
                .filter(menu -> menu != null && MENU_NAME.equals(menu.getName()))
                .findFirst().orElse(null);
    }

    private static boolean remove(JMenuBar menuBar) {
        JMenu menu = find(menuBar);
        if (menu != null) {
            menuBar.remove(menu);
        }
        return menu != null;
    }

    private static void refresh(JMenuBar menuBar) {
        if (menuBar instanceof MainMenuBar mainMenuBar) {
            mainMenuBar.refreshMenuBar();
        } else {
            menuBar.revalidate();
            menuBar.repaint();
        }
    }

    private static JMenu buildMenu(MCreator mcreator, String[] apiLines) {
        JMenu menu = new JMenu(L10N.t("plugin.photon.workspacemenu.title"));
        menu.setName(MENU_NAME);
        menu.setIcon(IconUtils.load("32px_photon.photonplugin", 32));
        JMenuItem backup = item(L10N.t("plugin.photon.workspacemenu.backup.title"), L10N.t("plugin.photon.workspacemenu.backup.tooltip"), "32px_photon.backup",
                () -> BackupMenuDialog.show(mcreator));
        backup.setName(BACKUP_ITEM);
        menu.add(backup);
        menu.add(item(L10N.t("plugin.photon.workspacemenu.settings.title"), L10N.t("plugin.photon.workspacemenu.settings.tooltip"), "32px_photon.settings",
                () -> SettingsDialog.show(mcreator)));
        menu.addSeparator();
        menu.add(item(L10N.t("plugin.photon.workspacemenu.about"), L10N.t("plugin.photon.workspacemenu.about.tooltip"), "32px_photon.about",
                () -> AboutDialog.show(mcreator, apiLines)));
        applyVisibility(menu, PhotonSettings.of(mcreator.getWorkspaceFolder()));
        return menu;
    }

    private static void applyVisibility(JMenu menu, PhotonSettings settings) {
        Arrays.stream(menu.getMenuComponents()).filter(item -> BACKUP_ITEM.equals(item.getName()))
                .forEach(item -> item.setVisible(settings.backupEnabled()));
    }

    private static JMenuItem item(String label, String tooltip, String iconKey, Runnable action) {
        JMenuItem item = new JMenuItem(label);
        item.setToolTipText(tooltip);
        item.setIcon(IconUtils.load(iconKey, 32));
        item.addActionListener(e -> action.run());
        return item;
    }
}
