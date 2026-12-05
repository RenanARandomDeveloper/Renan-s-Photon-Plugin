package net.renan.photonplugin.ui.browser.action;

import net.mcreator.ui.MCreator;
import net.mcreator.ui.dialogs.file.FileDialogs;
import net.mcreator.ui.init.L10N;
import net.renan.photonplugin.io.PhotonLog;
import net.renan.photonplugin.ui.browser.BrowserPanel;
import net.renan.photonplugin.ui.browser.MenuMessages;
import net.renan.photonplugin.ui.browser.MenuToolbars;
import net.renan.photonplugin.ui.browser.conflict.ImportBatch;
import net.renan.photonplugin.ui.browser.dialogs.MenuDialogs;
import net.renan.photonplugin.ui.browser.naming.FileNameRules;

import javax.swing.*;
import java.io.File;
import java.util.Arrays;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

public final class ImportAction {

    private ImportAction() {
    }

    public static JButton buildImportButton(MCreator mcreator, BrowserPanel browser, Supplier<File> targetDirGetter, String extension) {
        return buildImportButton(mcreator, browser, targetDirGetter, extension, (targetDir, imported) -> {
        });
    }

    public static JButton buildImportButton(MCreator mcreator, BrowserPanel browser, Supplier<File> targetDirGetter,
                                            String extension, BiConsumer<File, List<File>> onImported) {
        boolean strict = FileNameRules.requiresStrictNaming(extension);
        return buildImportButton(mcreator, browser, targetDirGetter, () -> {
            File[] selected = FileDialogs.getMultiOpenDialog(mcreator, new String[]{extension});
            return selected == null ? List.of() : Arrays.asList(selected);
        }, source -> strict, onImported);
    }

    // For menus that choose the files to import themselves (e.g. a shader with its companion files). An empty list from
    // the picker means the user cancelled
    public static JButton buildImportButton(MCreator mcreator, BrowserPanel browser, Supplier<File> targetDirGetter,
                                            Supplier<List<File>> picker, Predicate<File> strictName,
                                            BiConsumer<File, List<File>> onImported) {
        return MenuToolbars.actionButton("plugin.photon.resourcemenu.import", "16px_photon.import", () -> {
            List<File> sources = picker.get();
            if (sources.isEmpty()) return;

            File targetDir;
            try {
                targetDir = browser.importTarget(targetDirGetter.get());
            } catch (Exception ex) {
                PhotonLog.error("Failed to resolve import target directory", ex);
                MenuDialogs.error(mcreator, L10N.t("plugin.photon.resourcemenu.import.failed") + MenuMessages.messageOf(ex));
                return;
            }
            browser.runImport(mcreator, new ImportBatch(mcreator, sources, targetDir, strictName),
                    imported -> onImported.accept(targetDir, imported),
                    (imported, suffix) -> MenuMessages.into(
                            MenuMessages.summary(imported.size(), 0, "plugin.photon.resourcemenu.action.imported"),
                            targetDir.getName()) + suffix);
        });
    }
}
