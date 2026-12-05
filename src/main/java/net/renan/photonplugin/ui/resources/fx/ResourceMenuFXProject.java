package net.renan.photonplugin.ui.resources.fx;

import net.mcreator.ui.MCreator;
import net.renan.photonplugin.ui.browser.BrowserPanel;
import net.renan.photonplugin.ui.browser.MenuToolbars;
import net.renan.photonplugin.ui.browser.action.*;
import net.renan.photonplugin.ui.browser.component.IconScaler;
import net.renan.photonplugin.viewer.common.PreviewMode;
import net.renan.photonplugin.viewer.ui.FxPreviewAttacher;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.util.function.Supplier;

public final class ResourceMenuFXProject {

    private static final String FXPROJ_EXTENSION = ".fxproj";

    private ResourceMenuFXProject() {
    }

    public static JPanel createFXPanel(MCreator mcreator, Supplier<File> targetDirGetter, boolean withPreview, PreviewMode mode) {
        BrowserPanel browser = new BrowserPanel(targetDirGetter, FXPROJ_EXTENSION,
                file -> IconScaler.loadScaled("64px_photon.fxproj", 64));

        Component[] toolbarItems = {
                ImportAction.buildImportButton(mcreator, browser, targetDirGetter, FXPROJ_EXTENSION),
                CloneAction.buildCloneButtonForBrowser(mcreator, browser, targetDirGetter),
                DeleteAction.buildDeleteButtonForBrowser(mcreator, browser),
                ExportAction.buildExportButtonForBrowser(mcreator, browser),
                RenameAction.buildRenameButtonForBrowser(mcreator, browser),
                MoveAction.buildMoveButtonForBrowser(mcreator, browser, targetDirGetter),
                CreateFolderAction.buildCreateFolderButtonForBrowser(mcreator, browser),
                FilterBar.buildFilterBarForBrowser(browser)
        };
        Component center = withPreview
                ? FxPreviewAttacher.attach(browser, browser::getSelectedFiles,
                () -> FxPreviewAttacher.workspaceAssetRoots(mcreator.getWorkspace().getWorkspaceFolder(), mode), mode)
                : browser;
        return MenuToolbars.assemblePanel(center, browser, targetDirGetter, null, toolbarItems);
    }
}