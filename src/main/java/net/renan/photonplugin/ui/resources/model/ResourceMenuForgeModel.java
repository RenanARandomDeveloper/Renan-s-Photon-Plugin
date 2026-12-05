package net.renan.photonplugin.ui.resources.model;

import net.mcreator.ui.MCreator;
import net.mcreator.ui.dialogs.file.FileDialogs;
import net.mcreator.ui.init.L10N;
import net.renan.photonplugin.io.PhotonLog;
import net.renan.photonplugin.ui.browser.BrowserPanel;
import net.renan.photonplugin.ui.browser.component.IconScaler;
import net.renan.photonplugin.ui.browser.naming.FileNameParts;

import javax.swing.*;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Objects;
import java.util.function.Supplier;
import java.util.regex.Matcher;

import static net.renan.photonplugin.ui.resources.model.ResourceMenuModel.*;

public final class ResourceMenuForgeModel {

    private ResourceMenuForgeModel() {
    }

    public static JPanel createPanel(MCreator mcreator, Supplier<File> objDirGetter, Supplier<File> jsonDirGetter) {
        BrowserPanel browser = new BrowserPanel(objDirGetter, OBJ_EXTENSION,
                file -> IconScaler.loadScaled("64px_photon.obj", 64));
        Supplier<JsonMirror> mirror = () -> new JsonMirror(objDirGetter.get(), jsonDirGetter.get());

        return ResourceMenuModel.createPanel(mcreator, browser, objDirGetter, jsonDirGetter, new Flavor(
                () -> FileDialogs.getMultiOpenDialog(mcreator, new String[]{OBJ_EXTENSION}),
                target -> mirror.get().writeJson(target),
                (source, target) -> mirror.get().cloneJson(source, target),
                (from, to) -> mirror.get().relocate(from, to)));
    }

    private record JsonMirror(File objRoot, File jsonRoot) {

        void relocate(File from, File to) {
            if (!to.isDirectory()) {
                relocateModel(from, to);
            } else if (relocateJsonFolder(mirrorJsonFolderFor(objRoot, jsonRoot, from), mirrorJsonFolderFor(objRoot, jsonRoot, to))) {
                fixReferences(to);
            }
        }

        void cloneJson(File source, File target) throws IOException {
            File sourceJson = jsonOf(source);
            if (sourceJson.exists()) {
                copyJsonFile(sourceJson, jsonOf(target));
                updateReference(target);
            } else {
                writeJson(target);
            }
        }

        void writeJson(File obj) throws IOException {
            File json = jsonOf(obj);
            if (!ensureParentDir(json)) {
                throw new IOException(L10N.t("plugin.photon.resourcemenu.error.create.dir", json.getParentFile().getAbsolutePath()));
            }
            Files.writeString(json.toPath(), """
                    {
                        "loader": "forge:obj",
                        "model": "%s",
                        "textures": {
                        },
                        "flip_v": true
                    }
                    """.formatted(modelPath(obj)));
        }

        private void relocateModel(File oldObj, File newObj) {
            relocateMtl(oldObj, newObj);
            File oldJson = jsonOf(oldObj);
            try {
                if (!oldJson.exists()) writeJson(newObj);
                else if (relocateJsonFile(oldJson, jsonOf(newObj))) updateReference(newObj);
            } catch (IOException ex) {
                PhotonLog.error("Failed to sync model json for '%s'", newObj.getAbsolutePath(), ex);
            }
        }

        private void fixReferences(File objFolder) {
            for (File child : Objects.requireNonNullElse(objFolder.listFiles(), new File[0])) {
                if (child.isDirectory()) {
                    fixReferences(child);
                } else if (hasExtension(child.getName(), OBJ_EXTENSION) && jsonOf(child).exists()) {
                    try {
                        updateReference(child);
                    } catch (IOException ex) {
                        PhotonLog.error("Failed to update model reference for '%s'", child.getAbsolutePath(), ex);
                    }
                }
            }
        }

        private void updateReference(File obj) throws IOException {
            File json = jsonOf(obj);
            String content = new String(Files.readAllBytes(json.toPath()), StandardCharsets.UTF_8);
            if (!content.contains("\"model\"")) {
                writeJson(obj);
                return;
            }
            Files.writeString(json.toPath(), content.replaceFirst("(\"model\"\\s*:\\s*\")[^\"]*(\")",
                    "$1" + Matcher.quoteReplacement(modelPath(obj)) + "$2"));
        }

        private File jsonOf(File obj) {
            return mirrorJsonFileFor(objRoot, jsonRoot, obj);
        }

        private String modelPath(File obj) {
            String relativeDir = relativeSubPath(objRoot, obj.getParentFile()).replace(File.separatorChar, '/');
            return "ldlib:models/obj/" + (relativeDir.isEmpty() ? "" : relativeDir + "/") + FileNameParts.of(obj).baseName() + OBJ_EXTENSION;
        }
    }
}