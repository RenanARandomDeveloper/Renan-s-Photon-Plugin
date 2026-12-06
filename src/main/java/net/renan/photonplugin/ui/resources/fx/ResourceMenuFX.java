package net.renan.photonplugin.ui.resources.fx;

import net.mcreator.ui.MCreator;
import net.mcreator.workspace.elements.ModElement;
import net.renan.photonplugin.blockly.effectlist.FXListManager;
import net.renan.photonplugin.preload.PreloadSync;
import net.renan.photonplugin.references.SourceScanner;
import net.renan.photonplugin.ui.browser.MenuToolbars;
import net.renan.photonplugin.ui.browser.dialogs.UsagesResultDialog.UsageGroup;
import net.renan.photonplugin.ui.browser.naming.FileNameParts;
import net.renan.photonplugin.ui.browser.naming.FileNameRules;
import net.renan.photonplugin.ui.browser.virtual.VirtualBrowserPanel;
import net.renan.photonplugin.ui.browser.virtual.VirtualResourceProfile;
import net.renan.photonplugin.ui.browser.virtual.VirtualToolbar;
import net.renan.photonplugin.viewer.common.PreviewMode;
import net.renan.photonplugin.viewer.common.render.PreviewDiagnostics;
import net.renan.photonplugin.viewer.common.render.asset.DefaultAssetInstaller;
import net.renan.photonplugin.viewer.ui.FXPreviewPanel;
import net.renan.photonplugin.viewer.ui.FxPreviewAttacher;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

public final class ResourceMenuFX {

    private ResourceMenuFX() {
    }

    private static VirtualResourceProfile profile(MCreator mcreator) {
        return new VirtualResourceProfile(FXListManager.FX_EXTENSION, "64px_photon.fx", "FX", FXListManager::addEntries,
                (workspace, files) -> {
                    FXListManager.removeEntries(workspace, files);
                    PreloadSync.removed(mcreator, files);
                },
                (workspace, from, to) -> {
                    FXListManager.renameEntry(workspace, from, to);
                    PreloadSync.renamed(mcreator, from, to);
                }, true,
                new VirtualResourceProfile.UsageTexts("plugin.photon.resourcemenu.search.usages",
                        "plugin.photon.resourcemenu.search.usages.no.selection", "plugin.photon.resourcemenu.search.usages.title"),
                ResourceMenuFX::usagesByName);
    }

    public static JPanel createFXPanel(MCreator mcreator, Supplier<File> targetDirGetter, boolean enablePreview, PreviewMode mode) {
        File workspaceFolder = mcreator.getWorkspace().getWorkspaceFolder();
        FXListManager.initialize(workspaceFolder, targetDirGetter.get());

        VirtualResourceProfile profile = profile(mcreator);
        VirtualBrowserPanel browser = new VirtualBrowserPanel(workspaceFolder, targetDirGetter, profile);

        Component[] toolbarItems = VirtualToolbar.build(mcreator, browser, imported -> profile.entriesAdded(workspaceFolder, imported));

        return MenuToolbars.assemblePanel(enablePreview ? withPreview(browser, workspaceFolder, targetDirGetter, mode) : browser,
                browser, targetDirGetter, (root, changed, kind) -> {
                    File file = changed.toFile();
                    boolean fx = FileNameRules.hasExtension(file, browser.getExtension());
                    switch (kind) {
                        case CREATE -> {
                            if (fx && !file.isDirectory()) FXListManager.addEntry(workspaceFolder, file);
                        }
                        case DELETE -> {
                            if (fx) {
                                FXListManager.removeEntry(workspaceFolder, file);
                                browser.getStore().removeFiles(List.of(file));
                                PreloadSync.request(mcreator);
                            }
                        }
                        case OVERFLOW -> {
                            FXListManager.syncFxDir(workspaceFolder, targetDirGetter.get());
                            PreloadSync.request(mcreator);
                        }
                    }
                }, toolbarItems);
    }

    // An FX is used by its file name
    private static List<UsageGroup> usagesByName(MCreator mcreator, List<File> targets) {
        Map<String, List<ModElement>> usages = new LinkedHashMap<>();
        targets.forEach(file -> usages.put(FileNameParts.of(file).baseName(), new ArrayList<>()));
        SourceScanner.scan(mcreator, (owner, referencedKeys) -> usages.forEach((fxName, found) -> {
            if (referencedKeys.contains(fxName) && !found.contains(owner)) found.add(owner);
        }));
        return usages.entrySet().stream()
                .map(entry -> new UsageGroup(entry.getKey() + FXListManager.FX_EXTENSION, entry.getValue())).toList();
    }

    private static Component withPreview(VirtualBrowserPanel browser, File workspaceFolder, Supplier<File> targetDirGetter, PreviewMode mode) {
        File defaultAssetsRoot = DefaultAssetInstaller.ensureInstalled(workspaceFolder, PreviewDiagnostics.CONSOLE);
        File gameRunDir = new File(workspaceFolder, "run");
        Supplier<List<File>> assetsRootsGetter = () -> {
            File runAssetsRoot = targetDirGetter.get().getParentFile().getParentFile();
            return defaultAssetsRoot != null ? List.of(runAssetsRoot, defaultAssetsRoot, gameRunDir) : List.of(runAssetsRoot, gameRunDir);
        };
        FXPreviewPanel preview = new FXPreviewPanel(assetsRootsGetter, mode);
        browser.setSelectionListener(selected -> preview.setSelectedFile(selected.size() == 1 ? selected.get(0) : null));

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, browser, preview);
        split.setOpaque(false);
        split.setContinuousLayout(true);
        split.setOneTouchExpandable(true);
        split.setDividerSize(6);
        split.setBorder(BorderFactory.createEmptyBorder());
        FxPreviewAttacher.installProportionalDivider(split);
        return split;
    }
}