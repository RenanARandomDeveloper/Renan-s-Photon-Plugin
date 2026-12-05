package net.renan.photonplugin.ui.resources;

import net.mcreator.ui.MCreator;
import net.mcreator.ui.init.L10N;
import net.renan.photonplugin.ui.browser.BrowserPanel;
import net.renan.photonplugin.ui.browser.MenuToolbars;
import net.renan.photonplugin.ui.browser.action.*;
import net.renan.photonplugin.ui.browser.component.IconScaler;
import net.renan.photonplugin.ui.browser.dialogs.FileChooserCompat;
import net.renan.photonplugin.ui.browser.naming.FileNameRules;

import javax.swing.*;
import java.io.File;
import java.util.*;
import java.util.function.Supplier;

public final class ResourceMenuShader {

    private static final String FSH_EXTENSION = ".fsh";
    private static final String JSON_EXTENSION = ".json";
    private static final String VSH_EXTENSION = ".vsh";
    private static final Companion JSON_COMPANION = new Companion(JSON_EXTENSION,
            "plugin.photon.resourcemenu.shader.import.json.title",
            "plugin.photon.resourcemenu.shader.import.json.prompt",
            "plugin.photon.resourcemenu.shader.import.filter.json");
    private static final Companion VSH_COMPANION = new Companion(VSH_EXTENSION,
            "plugin.photon.resourcemenu.shader.import.vsh.title",
            "plugin.photon.resourcemenu.shader.import.vsh.prompt",
            "plugin.photon.resourcemenu.shader.import.filter.vsh");

    private ResourceMenuShader() {
    }

    public static JPanel createFXPanel(MCreator mcreator, Supplier<File> targetDirGetter) {
        BrowserPanel browser = new BrowserPanel(targetDirGetter, FSH_EXTENSION,
                Set.of(FSH_EXTENSION, JSON_EXTENSION, VSH_EXTENSION), ResourceMenuShader::shaderIcon);

        return MenuToolbars.assemblePanel(browser, targetDirGetter,
                ImportAction.buildImportButton(mcreator, browser, targetDirGetter, () -> collectShaderSources(mcreator),
                        source -> FileNameRules.requiresStrictNaming(shaderExtensionOf(source.getName())), (targetDir, imported) -> {
                        }),
                CloneAction.buildCloneButtonForBrowser(mcreator, browser, targetDirGetter),
                DeleteAction.buildDeleteButtonForBrowser(mcreator, browser),
                ExportAction.buildExportButtonForBrowser(mcreator, browser),
                RenameAction.buildRenameButtonForBrowser(mcreator, browser),
                MoveAction.buildMoveButtonForBrowser(mcreator, browser, targetDirGetter),
                CreateFolderAction.buildCreateFolderButtonForBrowser(mcreator, browser),
                FilterBar.buildFilterBarForBrowser(browser));
    }

    private static Icon shaderIcon(File file) {
        String extension = shaderExtensionOf(file.getName());
        Icon icon = FSH_EXTENSION.equals(extension) ? null : IconScaler.loadScaled("64px_photon" + extension, 64);
        return icon != null ? icon : IconScaler.loadScaled("64px_photon.fsh", 64);
    }

    private static String shaderExtensionOf(String fileName) {
        String lower = fileName.toLowerCase(Locale.ROOT);
        if (lower.endsWith(JSON_EXTENSION)) return JSON_EXTENSION;
        return lower.endsWith(VSH_EXTENSION) ? VSH_EXTENSION : FSH_EXTENSION;
    }

    private static File promptCompanionFor(MCreator mcreator, File fshFile, Companion companion) {
        int choice = JOptionPane.showConfirmDialog(mcreator, L10N.t(companion.promptKey(), fshFile.getName()),
                L10N.t(companion.titleKey()), JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
        if (choice != JOptionPane.OK_OPTION) return null;

        File[] selected = FileChooserCompat.open(mcreator, false, L10N.t(companion.filterKey()), "*" + companion.extension());
        return selected.length > 0 ? selected[0] : null;
    }

    private static List<File> collectShaderSources(MCreator mcreator) {
        File[] fshFiles = FileChooserCompat.open(mcreator, true,
                L10N.t("plugin.photon.resourcemenu.shader.import.filter.fsh"), "*" + FSH_EXTENSION);
        List<File> sources = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (File fsh : fshFiles) {
            for (File file : new File[]{fsh, promptCompanionFor(mcreator, fsh, JSON_COMPANION), promptCompanionFor(mcreator, fsh, VSH_COMPANION)}) {
                if (file != null && seen.add(file.getAbsolutePath())) sources.add(file);
            }
        }
        return sources;
    }

    private record Companion(String extension, String titleKey, String promptKey, String filterKey) {
    }
}