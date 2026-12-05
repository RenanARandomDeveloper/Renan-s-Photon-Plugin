package net.renan.photonplugin.ui.workspace;

import net.mcreator.ui.MCreator;
import net.renan.photonplugin.PhotonMetadata;

import java.util.List;
import java.util.Objects;

public final class WorkspaceMenuNeo {
    private static final String DEFAULT_VERSION = "1.21.1";
    private static final List<String> NEWER_VERSIONS = List.of("26.1.2", "26.2", "26.3");

    private WorkspaceMenuNeo() {
    }

    public static void setupMenu(MCreator mcreator) {
        PhotonMetadata.ApiVersions versions = PhotonMetadata.getApiVersions(resolveYamlFlavorKey(mcreator));
        MenuBar.install(mcreator, "Photon2 API: " + versions.photonVersion(), "LDLib2 API: " + versions.ldLibVersion());
    }

    public static void removeMenu(MCreator mcreator) {
        MenuBar.uninstall(mcreator);
    }

    private static String resolveYamlFlavorKey(MCreator mcreator) {
        var generator = mcreator.getGenerator();
        String name = generator == null ? "" : Objects.requireNonNullElse(generator.getGeneratorName(), "");
        return "neoforge-" + NEWER_VERSIONS.stream().filter(name::contains).findFirst().orElse(DEFAULT_VERSION);
    }
}
