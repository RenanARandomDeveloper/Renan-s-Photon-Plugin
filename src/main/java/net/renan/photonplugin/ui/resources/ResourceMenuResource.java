package net.renan.photonplugin.ui.resources;

import net.mcreator.ui.MCreator;
import net.mcreator.ui.init.L10N;
import net.renan.photonplugin.ui.browser.BrowserPanel;
import net.renan.photonplugin.ui.browser.MenuToolbars;
import net.renan.photonplugin.ui.browser.action.*;
import net.renan.photonplugin.ui.browser.component.IconScaler;
import net.renan.photonplugin.ui.browser.dialogs.MenuDialogs;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionListener;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

public final class ResourceMenuResource {

    private static final String RESOURCE_EXTENSION = ".nbt";
    private static final String FOLDER_DISABLED = "plugin.photon.resourcemenu.resource.folder.operation.disabled";

    private ResourceMenuResource() {
    }

    public static JPanel createFXPanel(MCreator mcreator, Supplier<File> targetDir) {
        return createFXPanel(mcreator, targetDir, false);
    }

    public static JPanel createFXPanel(MCreator mcreator, Supplier<File> targetDir, boolean restrictOperations) {
        BrowserPanel browser = new BrowserPanel(targetDir, RESOURCE_EXTENSION,
                file -> IconScaler.loadScaled("64px_photon.resource", 64));
        browser.setDragAndDropEnabled(!restrictOperations);

        JButton importButton = ImportAction.buildImportButton(mcreator, browser, targetDir, RESOURCE_EXTENSION);
        JButton cloneButton = CloneAction.buildCloneButtonForBrowser(mcreator, browser, targetDir);
        BooleanSupplier foldersSelected = () -> !browser.getSelectedFolders().isEmpty();
        JButton deleteButton = restrictOperations
                ? DeleteAction.buildDeleteButton(browser, () -> {
            if (foldersSelected.getAsBoolean()) MenuDialogs.warning(mcreator, L10N.t(FOLDER_DISABLED));
            else DeleteAction.deleteSelected(mcreator, browser);
        })
                : DeleteAction.buildDeleteButtonForBrowser(mcreator, browser);
        JButton exportButton = ExportAction.buildExportButtonForBrowser(mcreator, browser);
        JButton renameButton = RenameAction.buildRenameButtonForBrowser(mcreator, browser);
        List<Component> items = new ArrayList<>(List.of(importButton, cloneButton, deleteButton, exportButton, renameButton));

        if (restrictOperations) {
            guard(importButton, mcreator, "plugin.photon.resourcemenu.resource.import.requires.folder",
                    () -> browser.getCurrentDir().equals(targetDir.get()));
            for (JButton button : List.of(cloneButton, renameButton))
                guard(button, mcreator, FOLDER_DISABLED, foldersSelected);
        } else {
            items.add(MoveAction.buildMoveButtonForBrowser(mcreator, browser, targetDir));
            items.add(CreateFolderAction.buildCreateFolderButtonForBrowser(mcreator, browser));
        }
        items.add(FilterBar.buildFilterBarForBrowser(browser));
        return MenuToolbars.assemblePanel(browser, targetDir, items.toArray(Component[]::new));
    }

    private static void guard(JButton button, MCreator mcreator, String messageKey, BooleanSupplier blocked) {
        ActionListener[] originals = button.getActionListeners();
        for (ActionListener listener : originals) button.removeActionListener(listener);
        button.addActionListener(e -> {
            if (blocked.getAsBoolean()) {
                MenuDialogs.warning(mcreator, L10N.t(messageKey));
                return;
            }
            for (ActionListener listener : originals) listener.actionPerformed(e);
        });
    }
}