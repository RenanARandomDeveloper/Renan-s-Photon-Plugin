package net.renan.photonplugin.copiers;

import net.renan.photonplugin.copiers.CopyFilesToAssetsFolder.Mapping;

import java.io.File;
import java.util.List;
import java.util.Set;

public final class CopyFilesToAssetsFolderNeo {
    private static final Set<String> STAGING_FOLDERS = Set.of("fx_projects", "editor_layouts");

    private static final List<Mapping> MAPPINGS = List.of(
            new Mapping("run/ldlib2", Mapping.RESOURCES, STAGING_FOLDERS),
            new Mapping("run/photon", "src/main/resources/assets/photon", STAGING_FOLDERS));

    private CopyFilesToAssetsFolderNeo() {
    }

    public static void startSync(File workspaceRoot) {
        CopyFilesToAssetsFolder.start(workspaceRoot, MAPPINGS);
    }

    public static void stopSync(File workspaceRoot) {
        CopyFilesToAssetsFolder.stop(workspaceRoot);
    }
}