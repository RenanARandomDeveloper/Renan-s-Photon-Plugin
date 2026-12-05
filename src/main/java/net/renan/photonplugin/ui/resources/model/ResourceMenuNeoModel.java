package net.renan.photonplugin.ui.resources.model;

import net.mcreator.ui.MCreator;
import net.mcreator.ui.init.L10N;
import net.renan.photonplugin.ui.browser.BrowserPanel;
import net.renan.photonplugin.ui.browser.component.IconScaler;
import net.renan.photonplugin.ui.browser.dialogs.FileChooserCompat;

import javax.swing.*;
import java.io.File;
import java.io.IOException;
import java.util.Set;
import java.util.function.Supplier;

import static net.renan.photonplugin.ui.resources.model.ResourceMenuModel.*;

public final class ResourceMenuNeoModel {

    private ResourceMenuNeoModel() {
    }

    public static JPanel createFXPanel(MCreator mcreator, Supplier<File> modelsDirGetter) {
        BrowserPanel browser = new BrowserPanel(modelsDirGetter, OBJ_EXTENSION,
                Set.of(OBJ_EXTENSION, JSON_EXTENSION, GLB_EXTENSION, GLTF_EXTENSION), ResourceMenuNeoModel::modelIcon);

        return ResourceMenuModel.createPanel(mcreator, browser, modelsDirGetter, modelsDirGetter, new Flavor(
                () -> FileChooserCompat.open(mcreator, true, L10N.t("plugin.photon.resourcemenu.model.import.filter.all"),
                        "*" + OBJ_EXTENSION, "*" + JSON_EXTENSION, "*" + GLB_EXTENSION, "*" + GLTF_EXTENSION),
                target -> {
                },
                (source, target) -> cloneJson(modelsDirGetter.get(), source, target),
                (from, to) -> relocate(modelsDirGetter.get(), from, to)));
    }

    private static Icon modelIcon(File file) {
        String name = file.getName();
        String kind = hasExtension(name, JSON_EXTENSION) ? "json" : isGltfFileName(name) ? "gltf" : "obj";
        Icon icon = IconScaler.loadScaled("64px_photon." + kind, 64);
        return icon != null ? icon : IconScaler.loadScaled("64px_photon.obj", 64);
    }

    private static void cloneJson(File root, File source, File target) throws IOException {
        File sourceJson = mirrorJsonFileFor(root, source);
        if (sourceJson.exists()) copyJsonFile(sourceJson, mirrorJsonFileFor(root, target));
    }

    private static void relocate(File root, File from, File to) {
        if (to.isDirectory()) {
            relocateJsonFolder(mirrorJsonFolderFor(root, from), mirrorJsonFolderFor(root, to));
        } else if (!isGltfFileName(from.getName())) {
            relocateMtl(from, to);
            File oldJson = mirrorJsonFileFor(root, from);
            if (oldJson.exists()) relocateJsonFile(oldJson, mirrorJsonFileFor(root, to));
        }
    }
}