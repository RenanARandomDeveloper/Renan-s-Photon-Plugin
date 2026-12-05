package net.renan.photonplugin.ui.resources;

import net.mcreator.ui.MCreator;
import net.renan.photonplugin.ui.resources.fx.ResourceMenuFX;
import net.renan.photonplugin.ui.resources.fx.ResourceMenuFXProject;
import net.renan.photonplugin.ui.resources.model.ResourceMenuForgeModel;
import net.renan.photonplugin.viewer.common.PreviewMode;

import javax.swing.*;

import static net.renan.photonplugin.ui.resources.ResourceTabManager.tab;
import static net.renan.photonplugin.ui.resources.ResourceTabManager.workspaceDir;

public final class ResourceMenusForge {
    private static final String TARGET_DIR_FX = "run/ldlib/assets/photon/fx";
    private static final String TARGET_DIR_FXPROJ = "run/ldlib/projects/fxproj";
    private static final String TARGET_DIR_TEXTURE = "run/ldlib/assets/ldlib/textures";
    private static final String TARGET_DIR_RESOURCE = "run/ldlib/assets/resources";
    private static final String TARGET_DIR_MODEL_OBJ = "run/ldlib/assets/ldlib/models/obj";
    private static final String TARGET_DIR_MODEL_JSON = "run/ldlib/assets/ldlib/models/block";
    private static final String TARGET_DIR_SHADER = "run/ldlib/assets/ldlib/shaders/core";

    private ResourceMenusForge() {
    }

    public static void setupMenu(MCreator mc) {
        ResourceTabManager.install(mc, ResourceMenusForge::createCombinedPanel);
    }

    public static void removeMenu(MCreator mc) {
        ResourceTabManager.uninstall(mc);
    }

    private static JPanel createCombinedPanel(MCreator mc) {
        return ResourceTabManager.combine(
                tab("plugin.photon.resourcemenu.tab.fx",
                        () -> ResourceMenuFX.createFXPanel(mc, workspaceDir(mc, TARGET_DIR_FX), true, PreviewMode.FORGE)),
                tab("plugin.photon.resourcemenu.tab.fxproj",
                        () -> ResourceMenuFXProject.createFXPanel(mc, workspaceDir(mc, TARGET_DIR_FXPROJ), true, PreviewMode.FORGE)),
                tab("plugin.photon.resourcemenu.tab.mesh.model",
                        () -> ResourceMenuForgeModel.createPanel(mc,
                                workspaceDir(mc, TARGET_DIR_MODEL_OBJ), workspaceDir(mc, TARGET_DIR_MODEL_JSON))),
                tab("plugin.photon.resourcemenu.tab.textures",
                        () -> ResourceMenuTexture.createFXPanel(mc, workspaceDir(mc, TARGET_DIR_TEXTURE))),
                tab("plugin.photon.resourcemenu.tab.shader",
                        () -> ResourceMenuShader.createFXPanel(mc, workspaceDir(mc, TARGET_DIR_SHADER))),
                tab("plugin.photon.resourcemenu.tab.resource",
                        () -> ResourceMenuResource.createFXPanel(mc, workspaceDir(mc, TARGET_DIR_RESOURCE), true)));
    }
}
