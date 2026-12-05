package net.renan.photonplugin.foldercreators;

import java.io.File;

public final class FolderCreatorForge {

    private FolderCreatorForge() {
    }

    public static void createStructure(File workspaceRoot) {
        FolderCreator.buildStructure(workspaceRoot, "run/ldlib",
                "assets/photon/fx",
                "assets/ldlib/textures",
                "assets/resources/colors",
                "assets/resources/curves",
                "assets/resources/gradients",
                "assets/resources/material",
                "assets/resources/mesh",
                "projects/fxproj",
                "assets/ldlib/shaders/core",
                "assets/ldlib/models/block",
                "assets/ldlib/models/obj");
    }
}