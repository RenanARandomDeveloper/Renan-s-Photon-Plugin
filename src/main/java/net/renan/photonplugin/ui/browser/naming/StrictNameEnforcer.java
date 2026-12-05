package net.renan.photonplugin.ui.browser.naming;

import net.mcreator.ui.init.L10N;
import net.renan.photonplugin.io.PhotonLog;
import net.renan.photonplugin.ui.browser.component.EdtSupport;
import net.renan.photonplugin.ui.browser.dialogs.MenuDialogs;
import net.renan.photonplugin.ui.browser.fs.FileOps;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

// Makes sure files of the strict-naming extensions (see FileNameRules) have valid names, renaming them and asking the
// user when needed. The Blocking methods wait for the user's answers in dialogs.
public final class StrictNameEnforcer {

    private StrictNameEnforcer() {
    }

    // The extension has to match exactly too, so a file called .PNG is also fixed
    private static boolean hasValidName(File file, String extension) {
        FileNameParts parts = FileNameParts.of(file);
        return FileNameRules.isValidStrictFileName(parts.baseName()) && parts.extension().equals(extension);
    }

    // Asks for another name until the user types a valid one that doesn't clash with an existing file (exceptFile itself
    // doesn't count). Cancelling a prompt just asks again; returns null only if the operation was aborted
    private static String promptUniqueNameOnConflictBlocking(Component parent, File dir, String conflictingName,
                                                             String extension, File exceptFile) {
        MenuDialogs.show(parent, L10N.t("plugin.photon.resourcemenu.name.conflict.blocking.message", conflictingName),
                L10N.t("plugin.photon.resourcemenu.operation.warning"), JOptionPane.WARNING_MESSAGE);
        String prefill = conflictingName;
        while (!EdtSupport.isAborted()) {
            String typed = MenuDialogs.ask(parent, L10N.t("plugin.photon.resourcemenu.name.manual.entry.message"), prefill);
            if (typed == null) continue;
            if (typed.isEmpty() || !FileNameRules.isValidStrictFileName(typed)) {
                MenuDialogs.error(parent, L10N.t(typed.isEmpty()
                        ? "plugin.photon.resourcemenu.rename.empty.name.error"
                        : "plugin.photon.resourcemenu.rename.invalid.chars.error"));
                prefill = typed;
                continue;
            }
            File candidate = new File(dir, typed + extension);
            if (candidate.exists() && !candidate.equals(exceptFile)) {
                MenuDialogs.error(parent, L10N.t("plugin.photon.resourcemenu.overwrite.rename.still.conflicts", candidate.getName()));
                prefill = typed;
                continue;
            }
            return typed;
        }
        return null;
    }

    public static File enforceValidNameBlocking(Component parent, File file, String extension) {
        return enforceValidNameBlocking(parent, file, extension, InvalidNameResolver.blocking(1));
    }

    // Renames the file to a valid name when it doesn't have one and returns the file as it is afterwards: the renamed
    // one, or the original if it was left as it is. Directories, missing files and other extensions come back untouched.
    // A failed rename is reported once; if the same name fails again, the user can retry or leave the file as it is
    public static File enforceValidNameBlocking(Component parent, File file, String extension, InvalidNameResolver resolver) {
        if (file == null || !file.exists() || file.isDirectory()) return file;
        if (!FileNameRules.requiresStrictNaming(extension) || hasValidName(file, extension)) return file;

        File dir = file.getParentFile();
        File lastFailedDest = null;
        while (true) {
            String validName = resolver.resolve(parent, FileNameParts.of(file).baseName());
            if (validName == null) return file;

            File dest = new File(dir, validName + extension);
            if (FileOps.isSamePathExact(dest, file)) return file;

            // A destination that only differs in case is the file itself on case-insensitive file systems, not a
            // conflict
            if (dest.exists() && !FileOps.isSamePathIgnoreCase(dest, file)) {
                validName = promptUniqueNameOnConflictBlocking(parent, dir, validName, extension, file);
                if (validName == null) return file;
                dest = new File(dir, validName + extension);
                if (FileOps.isSamePathExact(dest, file)) return file;
            }

            if (FileOps.renameFile(file, dest)) return dest;

            PhotonLog.warn("Failed to auto-correct invalid file name: " + file.getAbsolutePath() + " -> " + dest.getAbsolutePath());
            String failure = L10N.t("plugin.photon.resourcemenu.rename.error") + "\n" + file.getName();
            if (dest.equals(lastFailedDest)) {
                Object[] retryOptions = {
                        L10N.t("plugin.photon.resourcemenu.rename.retry"),
                        L10N.t("plugin.photon.resourcemenu.rename.leave.as.is")
                };
                int choice = EdtSupport.onEdtChoice(() -> JOptionPane.showOptionDialog(parent, failure,
                        L10N.t("plugin.photon.resourcemenu.operation.error"), JOptionPane.DEFAULT_OPTION,
                        JOptionPane.ERROR_MESSAGE, null, retryOptions, retryOptions[0]));
                if (choice != 0) return file;
            } else {
                MenuDialogs.error(parent, failure);
            }
            lastFailedDest = dest;
        }
    }

    // Collects the files with the extension below dir, skipping the plugin's own temporaries and visiting each real
    // folder once (symlink loops)
    private static void collectFiles(File dir, String extension, List<File> result, Set<Path> visited) {
        if (dir == null || !dir.isDirectory()) return;
        try {
            if (!visited.add(dir.toPath().toRealPath())) return;
        } catch (IOException | RuntimeException ex) {
            return;
        }
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File child : children) {
            if (FileOps.isOwnTemporary(child)) continue;
            if (child.isDirectory()) collectFiles(child, extension, result, visited);
            else if (FileNameRules.hasExtension(child, extension)) result.add(child);
        }
    }

    // Checks every file with the extension below rootDir
    public static void validateExistingFileNamesBlocking(Component parent, File rootDir, String extension) {
        if (!FileNameRules.requiresStrictNaming(extension)) return;
        List<File> files = new ArrayList<>();
        collectFiles(rootDir, extension, files, new HashSet<>());
        validateFilesBlocking(parent, files, extension);
    }

    // The resolver is told how many names are invalid, so "apply to all" is only offered when there is more than one
    public static void validateFilesBlocking(Component parent, List<File> candidates, String extension) {
        if (!FileNameRules.requiresStrictNaming(extension)) return;
        InvalidNameResolver resolver = InvalidNameResolver.blocking(
                (int) candidates.stream().filter(file -> !hasValidName(file, extension)).count());
        for (File file : candidates) {
            if (Thread.currentThread().isInterrupted()) break;
            enforceValidNameBlocking(parent, file, extension, resolver);
        }
    }
}