package net.renan.photonplugin;

import net.mcreator.generator.GeneratorFlavor;
import net.mcreator.plugin.JavaPlugin;
import net.mcreator.plugin.Plugin;
import net.mcreator.plugin.events.WorkspaceSelectorLoadedEvent;
import net.mcreator.plugin.events.workspace.MCreatorLoadedEvent;
import net.mcreator.plugin.events.workspace.WorkspaceRefactoringEvent;
import net.mcreator.ui.MCreator;
import net.renan.photonplugin.backup.BackupForge;
import net.renan.photonplugin.backup.BackupNeo;
import net.renan.photonplugin.blockly.BlocklyListener;
import net.renan.photonplugin.copiers.CopyFilesToAssetsFolderForge;
import net.renan.photonplugin.copiers.CopyFilesToAssetsFolderNeo;
import net.renan.photonplugin.fixers.AssetPlacement;
import net.renan.photonplugin.fixers.ForgeMixinsExtra;
import net.renan.photonplugin.foldercreators.FolderCreatorForge;
import net.renan.photonplugin.foldercreators.FolderCreatorNeo;
import net.renan.photonplugin.generator.GeneratorPatch;
import net.renan.photonplugin.io.PhotonLog;
import net.renan.photonplugin.preload.PreloadSync;
import net.renan.photonplugin.ui.resources.ResourceMenusForge;
import net.renan.photonplugin.ui.resources.ResourceMenusNeo;
import net.renan.photonplugin.ui.workspace.WorkspaceMenuForge;
import net.renan.photonplugin.ui.workspace.WorkspaceMenuNeo;
import net.renan.photonplugin.viewer.ui.FxPreviewAttacher;

import javax.swing.*;
import java.util.List;

public final class Photon extends JavaPlugin {
    private static final String DEPENDENCY = "photon_plugin";
    private static final String MCREATOR_2025_2 = "2025002";

    public Photon(Plugin plugin) {
        super(plugin);
        PhotonMetadata.init(plugin);

        addListener(WorkspaceSelectorLoadedEvent.class, e -> GeneratorPatch.apply());
        addListener(MCreatorLoadedEvent.class, e -> sync(e.getMCreator(), false));
        addListener(WorkspaceRefactoringEvent.class, e -> sync(e.getMCreator(), true));

        guard("Photon plugin failed to register the Blockly bridge.", () -> {
            BlocklyListener.register(this);
            PhotonLog.info("Photon plugin was successfully loaded.");
        });
    }

    private static void sync(MCreator m, boolean stopFirst) {
        SwingUtilities.invokeLater(() -> guard("Failed to sync Photon systems.", () -> {
            var flavor = flavorOf(m);
            if (stopFirst) {
                PhotonLog.info("Deactivating generator flavor: %s", flavor.name());
                toggles(flavor, m).reversed().forEach(t -> guard("Deactivation step failed.", t.off()));
            }

            if (!dependsOnPhoton(m)) {
                PhotonLog.info("Photon inactive: workspace does not contain '%s' dependency.", DEPENDENCY);
                return;
            }

            PhotonLog.info("Activating generator flavor: %s", flavor.name());
            toggles(flavor, m).forEach(t -> guard("Activation step failed.", t.on()));
            guard("Failed to warm up the FX viewer.", () -> FxPreviewAttacher.warmUpBackend(m));
        }));
    }

    private static boolean dependsOnPhoton(MCreator m) {
        return m.getWorkspace().getWorkspaceSettings().getMCreatorDependencies().contains(DEPENDENCY);
    }

    private static GeneratorFlavor flavorOf(MCreator m) {
        return m.getGenerator().getGeneratorConfiguration().getGeneratorFlavor();
    }

    private static List<Toggle> toggles(GeneratorFlavor flavor, MCreator m) {
        var dir = m.getWorkspaceFolder();
        return switch (flavor) {
            case NEOFORGE -> List.of(
                    new Toggle(() -> AssetPlacement.startSync(dir), () -> AssetPlacement.stopSync(dir)),
                    new Toggle(() -> FolderCreatorNeo.createStructure(dir)),
                    new Toggle(() -> CopyFilesToAssetsFolderNeo.startSync(dir), () -> CopyFilesToAssetsFolderNeo.stopSync(dir)),
                    new Toggle(() -> PreloadSync.watch(m), () -> PreloadSync.unwatch(m)),
                    new Toggle(() -> ResourceMenusNeo.setupMenu(m), () -> ResourceMenusNeo.removeMenu(m)),
                    new Toggle(() -> WorkspaceMenuNeo.setupMenu(m), () -> WorkspaceMenuNeo.removeMenu(m)),
                    new Toggle(() -> BackupNeo.setup(m), () -> BackupNeo.shutdown(m)));
            case FORGE -> List.of(
                    new Toggle(() -> {
                        if (String.valueOf(m.getWorkspace().getMCreatorVersion()).startsWith(MCREATOR_2025_2)) {
                            ForgeMixinsExtra.execute(dir.toPath());
                        }
                    }),
                    new Toggle(() -> FolderCreatorForge.createStructure(dir)),
                    new Toggle(() -> CopyFilesToAssetsFolderForge.startSync(dir), () -> CopyFilesToAssetsFolderForge.stopSync(dir)),
                    new Toggle(() -> ResourceMenusForge.setupMenu(m), () -> ResourceMenusForge.removeMenu(m)),
                    new Toggle(() -> WorkspaceMenuForge.setupMenu(m), () -> WorkspaceMenuForge.removeMenu(m)),
                    new Toggle(() -> BackupForge.setup(m), () -> BackupForge.shutdown(m)));
            default ->
                    List.of(new Toggle(() -> PhotonLog.warn("Unknown or unsupported generator flavor: %s", flavor.name())));
        };
    }

    private static void guard(String failure, Step step) {
        try {
            step.run();
        } catch (Exception | LinkageError e) {
            PhotonLog.error(failure, e);
        }
    }

    private interface Step {
        void run() throws Exception;
    }

    private record Toggle(Step on, Step off) {
        Toggle(Step on) {
            this(on, () -> {
            });
        }
    }
}