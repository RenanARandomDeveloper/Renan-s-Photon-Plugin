package net.renan.photonplugin.foldercreators;

import java.io.File;

public final class FolderCreatorNeo {

    private FolderCreatorNeo() {
    }

    public static void createStructure(File workspaceRoot) {
        FolderCreator.buildStructure(workspaceRoot, "run/ldlib2",
                "assets/photon/fx",
                "assets/ldlib2/models",
                "assets/ldlib2/textures",
                "assets/ldlib2/shaders/core",
                "assets/ldlib2/resources/global",
                "assets/fx_projects");
    }
}