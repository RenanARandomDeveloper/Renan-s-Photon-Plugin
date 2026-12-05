package net.renan.photonplugin.ui.workspace;

import net.mcreator.ui.MCreator;
import net.renan.photonplugin.PhotonMetadata;

public final class WorkspaceMenuForge {
    private static final String YAML_FLAVOR_KEY = "forge-1.20.1";

    private WorkspaceMenuForge() {
    }

    public static void setupMenu(MCreator mcreator) {
        PhotonMetadata.ApiVersions versions = PhotonMetadata.getApiVersions(YAML_FLAVOR_KEY);
        MenuBar.install(mcreator, "Photon API: " + versions.photonVersion(), "LDLib API: " + versions.ldLibVersion());
    }

    public static void removeMenu(MCreator mcreator) {
        MenuBar.uninstall(mcreator);
    }
}
