package net.renan.photonplugin.backup;

import net.mcreator.ui.MCreator;

import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.io.File;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

public final class BackupModuleSupport {
    private BackupModuleSupport() {
    }

    // Watches run/photon plus any extra subfolders of run (e.g. ldlib). The CloseHook is registered only once,
    // even if setup gets called again for the same window.
    public static void setup(MCreator mcreator, String... extraRunSubfolders) {
        File workspace = mcreator.getWorkspaceFolder();
        Path run = workspace.toPath().resolve("run");
        List<Path> roots = Stream.concat(Arrays.stream(extraRunSubfolders), Stream.of("photon"))
                .distinct().map(run::resolve).toList();

        BackupService.forWorkspace(workspace).startAutoBackup(roots);
        if (Arrays.stream(mcreator.getComponentListeners()).noneMatch(CloseHook.class::isInstance)) {
            mcreator.addComponentListener(new CloseHook(workspace));
        }
    }

    public static void shutdown(MCreator mcreator) {
        BackupService.shutdownWorkspace(mcreator.getWorkspaceFolder());
    }

    // Shuts down the workspace's backup service when the MCreator window is hidden (workspace closed).
    private static final class CloseHook extends ComponentAdapter {
        private final File workspace;

        private CloseHook(File workspace) {
            this.workspace = workspace;
        }

        @Override
        public void componentHidden(ComponentEvent event) {
            BackupService.shutdownWorkspace(workspace);
        }
    }
}
