package net.renan.photonplugin.ui.browser.virtual;

import net.mcreator.ui.MCreator;
import net.renan.photonplugin.ui.browser.action.FilterBar;
import net.renan.photonplugin.ui.browser.action.ImportAction;
import net.renan.photonplugin.ui.browser.dialogs.UsagesResultDialog;
import net.renan.photonplugin.ui.browser.naming.FileNameRules;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.util.List;
import java.util.function.Consumer;

// The toolbar of the menus that show their files in virtual folders (FX and FX Pack). onImported runs after the imported
// files were put in the folder that's open
public final class VirtualToolbar {

    private VirtualToolbar() {
    }

    public static Component[] build(MCreator mcreator, VirtualBrowserPanel browser, Consumer<List<File>> onImported) {
        VirtualResourceProfile profile = browser.getProfile();
        return new Component[]{
                ImportAction.buildImportButton(mcreator, browser, browser::getRootDir, profile.extension(), (targetDir, imported) -> {
                    browser.getStore().assignIfVirtual(imported, browser.getCurrentDir());
                    onImported.accept(imported);
                }),
                VirtualCloneAction.build(mcreator, browser),
                VirtualDeleteAction.build(mcreator, browser),
                VirtualExportAction.build(mcreator, browser),
                VirtualRenameAction.build(mcreator, browser),
                VirtualMoveAction.build(mcreator, browser),
                VirtualCreateFolderAction.build(mcreator, browser),
                usagesButton(mcreator, browser, profile),
                FilterBar.buildFilterBarForBrowser(browser)
        };
    }

    private static JButton usagesButton(MCreator mcreator, VirtualBrowserPanel browser, VirtualResourceProfile profile) {
        VirtualResourceProfile.UsageTexts texts = profile.usageTexts();
        return UsagesResultDialog.searchButton(mcreator, browser, texts.buttonKey(), texts.noSelectionKey(), texts.titleKey(),
                file -> file.isFile() && FileNameRules.hasExtension(file, profile.extension()),
                files -> profile.usages().find(mcreator, files));
    }
}
