package net.renan.photonplugin.ui.browser.action;

import net.mcreator.ui.MCreator;
import net.mcreator.ui.init.L10N;
import net.renan.photonplugin.ui.browser.BrowserPanel;
import net.renan.photonplugin.ui.browser.MenuToolbars;
import net.renan.photonplugin.ui.browser.conflict.BulkConflictResolver;
import net.renan.photonplugin.ui.browser.dialogs.MenuDialogs;
import net.renan.photonplugin.ui.browser.fs.FileOps;
import net.renan.photonplugin.ui.browser.naming.FileNameParts;
import net.renan.photonplugin.ui.browser.naming.FileNameRules;
import net.renan.photonplugin.ui.browser.naming.InvalidNameResolver;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

public final class CloneAction {

    private CloneAction() {
    }

    public static JButton buildCloneButtonForBrowser(MCreator mcreator, BrowserPanel browser, Supplier<File> targetDirGetter) {
        return buildCloneButtonForBrowser(mcreator, browser, targetDirGetter, Options.DEFAULT);
    }

    public static JButton buildCloneButtonForBrowser(MCreator mcreator, BrowserPanel browser, Supplier<File> targetDirGetter,
                                                     Options options) {
        return MenuToolbars.actionButton("plugin.photon.resourcemenu.clone.element", "16px_photon.clone", () -> {
            List<File> files = browser.getSelectedFiles();
            List<File> folders = options.folders() ? browser.getSelectedDirectories() : List.of();
            if (!MenuDialogs.requireSelection(mcreator, files, folders)) return;

            File rootDir = targetDirGetter.get();
            if (!rootDir.exists()) rootDir.mkdirs();
            File currentDir = browser.getCurrentDir();
            File destDir = currentDir.exists() ? currentDir : rootDir;
            Batch batch = new Batch(mcreator, browser, files.size() + folders.size());
            batch.run(() -> {
                cloneFiles(batch, files, destDir, options);
                cloneFolders(batch, browser, folders, destDir);
            }, () -> batch.report(batch.summary("plugin.photon.resourcemenu.action.cloned")
                    + BulkConflictResolver.autoRenameNotice(batch.conflicts), null, !batch.cancelled));
        });
    }

    public static List<File> cloneFiles(Batch batch, List<File> sources, File destDir, Options options) {
        List<File> cloned = new ArrayList<>();
        for (File source : sources) {
            if (batch.cancelled) break;
            String progress = batch.progress();
            String name = promptCloneName(batch.parent, FileNameParts.of(source), progress, batch.names);
            if (name == null) {
                batch.cancelled = true;
                break;
            }
            File target = batch.resolve(new File(destDir, name + options.extensionOf().apply(source)));
            if (target == null) continue;
            try {
                options.copier().copy(source, target);
                cloned.add(target);
                batch.files++;
            } catch (Exception ex) {
                batch.alert(progress, "Failed to clone file '" + source.getAbsolutePath() + "' to '" + target.getAbsolutePath() + "'", ex);
            }
        }
        return cloned;
    }

    private static void cloneFolders(Batch batch, BrowserPanel browser, List<File> sources, File destDir) {
        for (File source : sources) {
            if (batch.cancelled) break;
            String progress = batch.progress();
            String name = promptCloneFolderName(batch.parent, browser.getFolderName(source), progress, batch.names);
            if (name == null) {
                batch.cancelled = true;
                break;
            }
            File target = new File(destDir, name);
            if (target.exists()) {
                target = batch.resolve(target);
                if (target == null) continue;
            }
            Boolean recursive = batch.askRecursive(source, "plugin.photon.resourcemenu.clone.folder.has.subfolders",
                    browser.getFolderName(source));
            if (recursive == null) break;
            cloneFolder(batch, source, target, recursive, progress);
        }
    }

    private static void cloneFolder(Batch batch, File source, File target, boolean recursive, String progress) {
        try {
            FileOps.replaceDirectory(target, () -> FileOps.copyFolder(source, target, recursive));
            batch.folders++;
        } catch (Exception ex) {
            batch.alert(progress, "Failed to clone folder '" + source.getAbsolutePath() + "' to '" + target.getAbsolutePath() + "'", ex);
        }
    }

    public static String promptCloneName(Component mcreator, FileNameParts parts, String progress, InvalidNameResolver nameResolver) {
        return promptName(mcreator, progress,
                L10N.t("plugin.photon.resourcemenu.clone.name.message", FileNameRules.canonicalExtension(parts.extension())), parts.baseName(),
                name -> nameResolver.resolveFor(mcreator, FileNameRules.withoutExtension(name, parts.extension()), parts.extension(), progress));
    }

    public static String promptCloneFolderName(Component mcreator, String currentFolderName, String progress, InvalidNameResolver nameResolver) {
        return promptName(mcreator, progress, L10N.t("plugin.photon.resourcemenu.clone.folder.name.message"), currentFolderName,
                name -> nameResolver.resolve(mcreator, name, progress, false));
    }

    private static String promptName(Component parent, String progress, String message, String current, Function<String, String> resolver) {
        while (true) {
            String name = MenuDialogs.ask(parent, progress + "  " + message + "\n"
                    + L10N.t("plugin.photon.resourcemenu.rename.current.name") + ": " + current, current + "_copy");
            if (name == null) return null;
            if (name.isEmpty()) {
                MenuDialogs.error(parent, progress + " " + L10N.t("plugin.photon.resourcemenu.rename.empty.name.error"));
                continue;
            }
            name = resolver.apply(name);
            if (name == null) continue;
            if (name.equalsIgnoreCase(current)) {
                MenuDialogs.error(parent, progress + " " + L10N.t("plugin.photon.resourcemenu.clone.same.name.error"));
                continue;
            }
            return name;
        }
    }

    @FunctionalInterface
    public interface FileCopier {
        void copy(File source, File target) throws Exception;
    }

    public record Options(boolean folders, Function<File, String> extensionOf, FileCopier copier) {

        public static final Options DEFAULT = new Options(true,
                source -> FileNameRules.canonicalExtension(FileNameParts.of(source).extension()), FileOps::copyReplacing);
    }
}
