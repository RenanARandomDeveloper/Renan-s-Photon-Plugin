package net.renan.photonplugin.ui.resources.fx;

import net.mcreator.ui.MCreator;
import net.renan.photonplugin.blockly.effectlist.FXListManager;
import net.renan.photonplugin.io.PhotonLog;
import net.renan.photonplugin.preload.PreloadSync;
import net.renan.photonplugin.references.FxPackUsageSearcher;
import net.renan.photonplugin.ui.browser.MenuToolbars;
import net.renan.photonplugin.ui.browser.dialogs.UsagesResultDialog.UsageGroup;
import net.renan.photonplugin.ui.browser.virtual.VirtualBrowserPanel;
import net.renan.photonplugin.ui.browser.virtual.VirtualResourceProfile;
import net.renan.photonplugin.ui.browser.virtual.VirtualToolbar;
import net.renan.photonplugin.viewer.ui.FxPreviewAttacher;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.util.List;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

public final class ResourceMenuNeoFXPack {

    private ResourceMenuNeoFXPack() {
    }

    private static VirtualResourceProfile profile(MCreator mcreator) {
        return new VirtualResourceProfile(FXListManager.FXPACK_EXTENSION, "64px_photon.fxpack", "FX Pack",
                FXListManager::addFxPackEntries,
                (workspace, files) -> {
                    FXListManager.removeFxPackEntries(workspace, files);
                    PreloadSync.removed(mcreator, files);
                },
                (workspace, from, to) -> {
                    FXListManager.renameFxPackEntry(workspace, from, to);
                    PreloadSync.renamed(mcreator, from, to);
                }, false,
                new VirtualResourceProfile.UsageTexts("plugin.photon.resourcemenu.search.fxpack.usages",
                        "plugin.photon.resourcemenu.search.fxpack.usages.no.selection",
                        "plugin.photon.resourcemenu.search.fxpack.usages.title"),
                ResourceMenuNeoFXPack::usages);
    }

    public static JPanel createFXPanel(MCreator mcreator, Supplier<File> targetDirGetter, boolean withPreview) {
        File workspaceFolder = mcreator.getWorkspace().getWorkspaceFolder();
        FxPackSync sync = new FxPackSync(mcreator, workspaceFolder, targetDirGetter);
        sync.syncNow();

        VirtualBrowserPanel browser = new VirtualBrowserPanel(workspaceFolder, targetDirGetter, profile(mcreator));

        Component[] toolbarItems = VirtualToolbar.build(mcreator, browser, imported -> {
            sync.requestSync();
            SwingUtilities.invokeLater(browser::refresh);
        });
        Component center = withPreview
                ? FxPreviewAttacher.attach(browser, browser::getSelectedFiles, () -> FxPreviewAttacher.workspaceAssetRoots(workspaceFolder))
                : browser;
        return MenuToolbars.assemblePanel(center, browser, targetDirGetter, (root, changed, kind) -> sync.requestSync(), toolbarItems);
    }

    // An FX Pack is used by the name of each .fx inside it
    private static List<UsageGroup> usages(MCreator mcreator, List<File> packs) {
        return FxPackUsageSearcher.search(mcreator, packs).stream()
                .map(pack -> new UsageGroup(pack.packName() + FxPackUsageSearcher.FXPACK_EXTENSION, pack.usedBy())).toList();
    }

    private static final class FxPackSync {

        private static final long DEBOUNCE_MILLIS = 400L;

        private final MCreator mcreator;
        private final File workspaceFolder;
        private final Supplier<File> fxPackDirGetter;
        private final ScheduledThreadPoolExecutor scheduler = createScheduler();
        private final AtomicBoolean pending = new AtomicBoolean();

        FxPackSync(MCreator mcreator, File workspaceFolder, Supplier<File> fxPackDirGetter) {
            this.mcreator = mcreator;
            this.workspaceFolder = workspaceFolder;
            this.fxPackDirGetter = fxPackDirGetter;
        }

        private static ScheduledThreadPoolExecutor createScheduler() {
            ScheduledThreadPoolExecutor executor = new ScheduledThreadPoolExecutor(1,
                    Thread.ofPlatform().name("Photon-FxPackSync").daemon().factory());
            executor.setKeepAliveTime(30L, TimeUnit.SECONDS);
            executor.allowCoreThreadTimeOut(true);
            return executor;
        }

        void requestSync() {
            if (!pending.compareAndSet(false, true)) return;
            scheduler.schedule(() -> {
                pending.set(false);
                try {
                    syncNow();
                } catch (RuntimeException | LinkageError e) {
                    PhotonLog.error("Failed to synchronize the FX pack list", e);
                }
            }, DEBOUNCE_MILLIS, TimeUnit.MILLISECONDS);
        }

        synchronized void syncNow() {
            if (workspaceFolder != null) FXListManager.syncFxPackDir(workspaceFolder, fxPackDirGetter.get());
            PreloadSync.request(mcreator);
        }
    }
}