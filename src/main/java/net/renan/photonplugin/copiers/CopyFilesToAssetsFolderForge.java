package net.renan.photonplugin.copiers;

import net.renan.photonplugin.copiers.CopyFilesToAssetsFolder.Mapping;

import java.io.File;
import java.util.List;
import java.util.Set;

public final class CopyFilesToAssetsFolderForge {
    private static final List<Mapping> MAPPINGS = List.of(
            new Mapping("run/ldlib", Mapping.RESOURCES, Set.of("projects")));

    private CopyFilesToAssetsFolderForge() {
    }

    public static void startSync(File workspaceRoot) {
        CopyFilesToAssetsFolder.start(workspaceRoot, MAPPINGS);
    }

    public static void stopSync(File workspaceRoot) {
        CopyFilesToAssetsFolder.stop(workspaceRoot);
    }
}