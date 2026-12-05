package net.renan.photonplugin.ui.resources.model;

import net.mcreator.ui.MCreator;
import net.mcreator.ui.dialogs.file.FileDialogs;
import net.mcreator.ui.init.L10N;
import net.renan.photonplugin.io.PhotonLog;
import net.renan.photonplugin.ui.browser.BrowserPanel;
import net.renan.photonplugin.ui.browser.MenuMessages;
import net.renan.photonplugin.ui.browser.MenuToolbars;
import net.renan.photonplugin.ui.browser.action.*;
import net.renan.photonplugin.ui.browser.component.EdtSupport;
import net.renan.photonplugin.ui.browser.conflict.ImportBatch;
import net.renan.photonplugin.ui.browser.dialogs.MenuDialogs;
import net.renan.photonplugin.ui.browser.fs.FileOps;
import net.renan.photonplugin.ui.browser.naming.FileNameParts;
import net.renan.photonplugin.ui.browser.naming.FileNameRules;

import javax.swing.*;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Stream;

public final class ResourceMenuModel {

    public static final String OBJ_EXTENSION = ".obj";
    public static final String MTL_EXTENSION = ".mtl";
    public static final String JSON_EXTENSION = ".json";
    public static final String GLB_EXTENSION = ".glb";
    public static final String GLTF_EXTENSION = ".gltf";

    private ResourceMenuModel() {
    }

    public static JPanel createPanel(MCreator mcreator, BrowserPanel browser, Supplier<File> objRoot, Supplier<File> jsonRoot,
                                     Flavor flavor) {
        browser.setPostMoveHook(flavor.relocated());
        return MenuToolbars.assemblePanel(browser, objRoot,
                importButton(mcreator, browser, objRoot, jsonRoot, flavor),
                CloneAction.buildCloneButtonForBrowser(mcreator, browser, objRoot, cloneOptions(flavor.cloneJson())),
                DeleteAction.buildDeleteButton(browser, () -> deleteSelected(mcreator, browser, objRoot, jsonRoot)),
                ExportAction.buildExportButtonForBrowser(mcreator, browser),
                RenameAction.buildRenameButtonForBrowser(mcreator, browser, flavor.relocated()),
                MoveAction.buildMoveButtonForBrowser(mcreator, browser, objRoot, flavor.relocated(), true),
                CreateFolderAction.buildCreateFolderButtonForBrowser(mcreator, browser),
                FilterBar.buildFilterBarForBrowser(browser));
    }

    public static boolean hasExtension(String fileName, String... extensions) {
        return Arrays.stream(extensions).anyMatch(extension -> FileNameRules.hasExtension(fileName, extension));
    }

    public static boolean isGltfFileName(String fileName) {
        return fileName != null && hasExtension(fileName, GLB_EXTENSION, GLTF_EXTENSION);
    }

    private static boolean isSingleFile(String fileName) {
        return hasExtension(fileName, JSON_EXTENSION, GLB_EXTENSION, GLTF_EXTENSION);
    }

    private static String cloneExtension(File source) {
        return Stream.of(JSON_EXTENSION, GLB_EXTENSION, GLTF_EXTENSION)
                .filter(extension -> hasExtension(source.getName(), extension))
                .findFirst().orElse(OBJ_EXTENSION);
    }

    public static File mtlFileFor(File objFile) {
        return new File(objFile.getParentFile(), FileNameParts.of(objFile).baseName() + MTL_EXTENSION);
    }

    public static String relativeSubPath(File root, File target) {
        if (target == null) return "";
        Path rootPath = canonicalPath(root);
        Path targetPath = canonicalPath(target);
        return targetPath.startsWith(rootPath) && !targetPath.equals(rootPath) ? rootPath.relativize(targetPath).toString() : "";
    }

    private static Path canonicalPath(File file) {
        try {
            return file.getCanonicalFile().toPath();
        } catch (IOException ex) {
            return file.toPath().toAbsolutePath().normalize();
        }
    }

    public static File mirrorJsonFolderFor(File objRoot, File jsonRoot, File objFolder) {
        String relDir = relativeSubPath(objRoot, objFolder);
        return relDir.isEmpty() ? jsonRoot : new File(jsonRoot, relDir);
    }

    public static File mirrorJsonFolderFor(File root, File folder) {
        return mirrorJsonFolderFor(root, root, folder);
    }

    public static File mirrorJsonFileFor(File objRoot, File jsonRoot, File objFile) {
        return new File(mirrorJsonFolderFor(objRoot, jsonRoot, objFile.getParentFile()), FileNameParts.of(objFile).baseName() + JSON_EXTENSION);
    }

    public static File mirrorJsonFileFor(File root, File objFile) {
        return mirrorJsonFileFor(root, root, objFile);
    }

    public static boolean ensureParentDir(File file) {
        File parent = file.getParentFile();
        return parent == null || parent.exists() || parent.mkdirs();
    }

    public static void relocateMtl(File oldObj, File newObj) {
        File oldMtl = mtlFileFor(oldObj);
        if (oldMtl.exists() && !FileOps.renameFile(oldMtl, mtlFileFor(newObj))) {
            PhotonLog.warn("Could not relocate companion .mtl file: " + oldMtl.getAbsolutePath());
        }
    }

    public static boolean relocateJsonFolder(File oldJson, File newJson) {
        if (!oldJson.exists()) return false;
        ensureParentDir(newJson);
        if (FileOps.renameFile(oldJson, newJson)) return true;
        PhotonLog.warn("Could not relocate mirrored json folder: " + oldJson.getAbsolutePath());
        return false;
    }

    public static boolean relocateJsonFile(File oldJson, File newJson) {
        if (!ensureParentDir(newJson)) {
            PhotonLog.warn("Could not create mirrored json directory: " + newJson.getParentFile().getAbsolutePath());
        }
        if (FileOps.renameFile(oldJson, newJson)) return true;
        PhotonLog.warn("Could not relocate companion .json file: " + oldJson.getAbsolutePath());
        return false;
    }

    public static void copyJsonFile(File sourceJson, File targetJson) throws IOException {
        ensureParentDir(targetJson);
        targetJson.delete();
        FileOps.copyReplacing(sourceJson, targetJson);
    }

    private static CloneAction.Options cloneOptions(CloneAction.FileCopier cloneJson) {
        return new CloneAction.Options(false, ResourceMenuModel::cloneExtension, (source, target) -> {
            FileOps.copyReplacing(source, target);
            if (isSingleFile(source.getName())) return;
            File sourceMtl = mtlFileFor(source);
            if (sourceMtl.exists()) FileOps.copyReplacing(sourceMtl, mtlFileFor(target));
            cloneJson.copy(source, target);
        });
    }

    private static boolean confirm(MCreator mcreator, String message, String title) {
        return JOptionPane.showConfirmDialog(mcreator, message, title, JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE)
                == JOptionPane.YES_OPTION;
    }

    private static void deleteSelected(MCreator mcreator, BrowserPanel browser, Supplier<File> objDirGetter, Supplier<File> jsonDirGetter) {
        List<File> files = browser.getSelectedFiles();
        List<File> folders = browser.getSelectedDirectories();
        if (!MenuDialogs.requireSelection(mcreator, files, folders)) return;

        if (!confirm(mcreator, MenuMessages.buildDeleteConfirmationMessage(browser, files, folders) + companionNotice(files),
                L10N.t("plugin.photon.resourcemenu.operation.warning"))) {
            MenuDialogs.canceled(mcreator);
            return;
        }

        File objRoot = objDirGetter.get();
        File jsonRoot = jsonDirGetter.get();
        Batch batch = new Batch(mcreator, browser, files.size() + folders.size());
        batch.run(() -> {
            for (File file : files) {
                List<File> companions = isSingleFile(file.getName()) ? List.of()
                        : List.of(mtlFileFor(file), mirrorJsonFileFor(objRoot, jsonRoot, file));
                // A file that is already gone was deleted as the companion of another selected file
                if (!file.delete() && file.exists()) {
                    batch.failed.add(file.getName());
                    continue;
                }
                companions.forEach(File::delete);
                batch.files++;
            }
            for (File folder : folders) {
                File jsonFolder = relativeSubPath(objRoot, folder).isEmpty() ? null : mirrorJsonFolderFor(objRoot, jsonRoot, folder);
                if (!FileOps.deleteRecursively(folder)) {
                    batch.failed.add(browser.getFolderName(folder));
                    continue;
                }
                if (jsonFolder != null && jsonFolder.exists()) FileOps.deleteRecursively(jsonFolder);
                batch.folders++;
            }
        }, () -> DeleteAction.report(batch, false));
    }

    private static String companionNotice(List<File> files) {
        long companions = files.stream().filter(file -> !isSingleFile(file.getName()) && mtlFileFor(file).exists()).count();
        return companions == 0 ? "" : "\n\n" + MenuMessages.tOr("plugin.photon.resourcemenu.delete.model.companions",
                "{0} companion .mtl file(s) will also be deleted.", (int) companions);
    }

    private static List<File> named(File[] files, Predicate<String> nameTest) {
        return Arrays.stream(files).filter(file -> nameTest.test(file.getName())).toList();
    }

    private static String skipped(int count, String l10nKey) {
        return count > 0 ? " (" + count + " " + L10N.t(l10nKey) + ")" : "";
    }

    private static JButton importButton(MCreator mcreator, BrowserPanel browser, Supplier<File> objRoot, Supplier<File> jsonRoot,
                                        Flavor flavor) {
        return MenuToolbars.actionButton("plugin.photon.resourcemenu.import", "16px_photon.import", () -> {
            File[] selected = flavor.chooser().get();
            if (selected == null || selected.length == 0) return;

            File targetDir = browser.importTarget(objRoot.get());
            File jsonTargetDir = mirrorJsonFolderFor(objRoot.get(), jsonRoot.get(), targetDir);

            ObjImport objImport = new ObjImport(mcreator, named(selected, name -> !isSingleFile(name)), targetDir, flavor.afterObjImport());
            ImportBatch gltfBatch = new ImportBatch(mcreator, named(selected, ResourceMenuModel::isGltfFileName), targetDir, src -> true);
            ImportBatch jsonBatch = new ImportBatch(mcreator, named(selected, name -> hasExtension(name, JSON_EXTENSION)),
                    jsonTargetDir, src -> true);

            browser.beginInternalMutation();
            EdtSupport.runFileTaskInBackground(mcreator, () -> {
                objImport.run();
                gltfBatch.run();
                jsonBatch.run();
                objImport.failed().addAll(gltfBatch.failed());
                objImport.failed().addAll(jsonBatch.failed());
            }, () -> {
                try {
                    int importedJson = jsonBatch.imported().size();
                    int importedModels = objImport.imported().size() + gltfBatch.imported().size();
                    String failures = MenuMessages.buildFailureSummary(objImport.failed());
                    if (importedModels > 0 || importedJson > 0) {
                        browser.refresh();
                        List<String> lines = new ArrayList<>();
                        if (importedModels > 0) {
                            lines.add(MenuMessages.into(MenuMessages.summary(importedModels, 0, "plugin.photon.resourcemenu.action.imported"),
                                    targetDir.getName()) + objImport.autoRenameNotice() + gltfBatch.autoRenameNotice());
                        }
                        if (importedJson > 0) {
                            lines.add(L10N.t("plugin.photon.resourcemenu.model.import.json.imported", importedJson, jsonTargetDir.getName())
                                    + jsonBatch.autoRenameNotice());
                        }
                        MenuDialogs.info(mcreator, String.join("\n", lines) + objImport.skippedSuffix() + failures);
                    } else if (!objImport.failed().isEmpty()) {
                        MenuDialogs.error(mcreator, L10N.t("plugin.photon.resourcemenu.import.failed") + failures);
                    } else {
                        MenuDialogs.canceled(mcreator);
                    }
                } finally {
                    browser.endInternalMutation();
                }
            });
        });
    }

    @FunctionalInterface
    public interface ObjHook {
        void after(File objTarget) throws IOException;
    }

    public record Flavor(Supplier<File[]> chooser, ObjHook afterObjImport, CloneAction.FileCopier cloneJson,
                         BiConsumer<File, File> relocated) {
    }

    private static final class ObjImport extends ImportBatch {

        private final MCreator mcreator;
        private final ObjHook hook;
        private final Map<File, File> mtlSources = new HashMap<>();
        private int skippedNoMtl;
        private int skippedMismatch;

        ObjImport(MCreator mcreator, List<File> sources, File targetDir, ObjHook hook) {
            super(mcreator, sources, targetDir, src -> true);
            this.mcreator = mcreator;
            this.hook = hook;
        }

        String skippedSuffix() {
            return skipped(skippedNoMtl, "plugin.photon.resourcemenu.model.import.skipped.no.mtl")
                    + skipped(skippedMismatch, "plugin.photon.resourcemenu.model.import.skipped.mtl.mismatch");
        }

        @Override
        protected boolean prepare(File source) {
            File mtlSource = pickMtl(source);
            if (mtlSource != null) mtlSources.put(source, mtlSource);
            return mtlSource != null;
        }

        @Override
        protected void copy(File source, File target) throws IOException {
            super.copy(source, target);
            FileOps.copyReplacing(mtlSources.remove(source), mtlFileFor(target));
            hook.after(target);
        }

        private File pickMtl(File source) {
            String expectedName = FileNameParts.of(source).baseName() + MTL_EXTENSION;
            return EdtSupport.onEdt(() -> {
                JOptionPane.showMessageDialog(mcreator, L10N.t("plugin.photon.resourcemenu.model.import.select.mtl.for", source.getName()));
                while (true) {
                    File picked = FileDialogs.getOpenDialog(mcreator, new String[]{MTL_EXTENSION});
                    if (picked == null) {
                        skippedNoMtl++;
                        return null;
                    }
                    if (picked.getName().equalsIgnoreCase(expectedName)) return picked;
                    String mismatch = L10N.t("plugin.photon.resourcemenu.model.import.mtl.name.mismatch.message", picked.getName(), expectedName);
                    if (!confirm(mcreator, mismatch, L10N.t("plugin.photon.resourcemenu.model.import.mtl.name.mismatch.title"))) {
                        skippedMismatch++;
                        return null;
                    }
                }
            });
        }
    }
}