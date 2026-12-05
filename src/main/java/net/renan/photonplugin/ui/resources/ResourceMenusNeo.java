package net.renan.photonplugin.ui.resources;

import net.mcreator.ui.MCreator;
import net.renan.photonplugin.ui.resources.fx.ResourceMenuFX;
import net.renan.photonplugin.ui.resources.fx.ResourceMenuFXProject;
import net.renan.photonplugin.ui.resources.fx.ResourceMenuNeoFXPack;
import net.renan.photonplugin.ui.resources.model.ResourceMenuNeoModel;
import net.renan.photonplugin.viewer.common.PreviewMode;

import javax.swing.*;

import static net.renan.photonplugin.ui.resources.ResourceTabManager.tab;
import static net.renan.photonplugin.ui.resources.ResourceTabManager.workspaceDir;

public final class ResourceMenusNeo {
    private static final String TARGET_DIR_FX = "run/ldlib2/assets/photon/fx";
    private static final String TARGET_DIR_FXPACK = "run/photon/fxpacks";
    private static final String TARGET_DIR_FXPROJ = "run/ldlib2/assets/fx_projects";
    private static final String TARGET_DIR_TEXTURE = "run/ldlib2/assets/ldlib2/textures";
    private static final String TARGET_DIR_MODEL = "run/ldlib2/assets/ldlib2/models";
    private static final String TARGET_DIR_RESOURCE = "run/ldlib2/assets/ldlib2/resources/";
    private static final String TARGET_DIR_SHADER = "run/ldlib2/assets/ldlib2/shaders/core";

    private ResourceMenusNeo() {
    }

    public static void setupMenu(MCreator mc) {
        ResourceTabManager.install(mc, ResourceMenusNeo::createCombinedPanel);
    }

    public static void removeMenu(MCreator mc) {
        ResourceTabManager.uninstall(mc);
    }

    private static JPanel createCombinedPanel(MCreator mc) {
        return ResourceTabManager.combine(
                tab("plugin.photon.resourcemenu.tab.fx",
                        () -> ResourceMenuFX.createFXPanel(mc, workspaceDir(mc, TARGET_DIR_FX), true, PreviewMode.NEOFORGE)),
                tab("plugin.photon.resourcemenu.tab.fxpack",
                        () -> ResourceMenuNeoFXPack.createFXPanel(mc, workspaceDir(mc, TARGET_DIR_FXPACK), true)),
                tab("plugin.photon.resourcemenu.tab.fxproj",
                        () -> ResourceMenuFXProject.createFXPanel(mc, workspaceDir(mc, TARGET_DIR_FXPROJ), true, PreviewMode.NEOFORGE)),
                tab("plugin.photon.resourcemenu.tab.model",
                        () -> ResourceMenuNeoModel.createFXPanel(mc, workspaceDir(mc, TARGET_DIR_MODEL))),
                tab("plugin.photon.resourcemenu.tab.textures",
                        () -> ResourceMenuTexture.createFXPanel(mc, workspaceDir(mc, TARGET_DIR_TEXTURE))),
                tab("plugin.photon.resourcemenu.tab.shader",
                        () -> ResourceMenuShader.createFXPanel(mc, workspaceDir(mc, TARGET_DIR_SHADER))),
                tab("plugin.photon.resourcemenu.tab.resource",
                        () -> ResourceMenuResource.createFXPanel(mc, workspaceDir(mc, TARGET_DIR_RESOURCE))));
    }
}
