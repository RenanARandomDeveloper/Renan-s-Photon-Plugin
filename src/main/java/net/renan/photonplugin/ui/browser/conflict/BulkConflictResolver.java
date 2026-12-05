package net.renan.photonplugin.ui.browser.conflict;

import net.mcreator.ui.init.L10N;
import net.renan.photonplugin.ui.browser.MenuMessages;
import net.renan.photonplugin.ui.browser.dialogs.ApplyAllPrompt;
import net.renan.photonplugin.ui.browser.dialogs.MenuDialogs;
import net.renan.photonplugin.ui.browser.naming.FileNameParts;
import net.renan.photonplugin.ui.browser.naming.FileNameRules;
import net.renan.photonplugin.ui.browser.naming.InvalidNameResolver;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

public class BulkConflictResolver {

    private final boolean allowSkip;
    private final boolean showApplyAll;
    private final List<String> autoRenamedNames = new ArrayList<>();
    private ConflictResolution.Action globalDecision;
    private boolean renameAll;
    private boolean cancelled;

    public BulkConflictResolver(int totalItems) {
        this(totalItems, true);
    }

    public BulkConflictResolver(int totalItems, boolean allowSkip) {
        this.allowSkip = allowSkip;
        this.showApplyAll = ApplyAllPrompt.offeredFor(totalItems);
    }

    public static int countConflicts(Collection<File> sources, File destDir) {
        return (int) sources.stream().filter(src -> src != null && new File(destDir, src.getName()).exists()).count();
    }

    public static String autoRenameNotice(BulkConflictResolver resolver) {
        if (resolver == null || resolver.autoRenamedNames.isEmpty()) return "";
        List<String> names = resolver.autoRenamedNames;
        StringBuilder sb = new StringBuilder("\n\n")
                .append(L10N.t("plugin.photon.resourcemenu.rename.auto.suffixed.notice", names.size()));
        return MenuMessages.appendPreview(sb, names.stream().map(name -> "    " + name).toList()).toString();
    }

    private static FileNameParts partsOf(File file) {
        return file.isDirectory() ? new FileNameParts(file.getName(), "") : FileNameParts.of(file);
    }

    private static File generateAutoRenameCandidate(File destFile) {
        FileNameParts parts = partsOf(destFile);
        String extension = FileNameRules.canonicalExtension(parts.extension());
        int counter = 1;
        File candidate;
        do {
            candidate = new File(destFile.getParentFile(), parts.baseName() + "_" + counter++ + extension);
        } while (candidate.exists());
        return candidate;
    }

    private static File promptRenameOnConflict(Component parent, File destFile) {
        FileNameParts parts = partsOf(destFile);
        boolean hasExt = !parts.extension().isEmpty();
        boolean strict = FileNameRules.requiresStrictNaming(parts.extension());
        String extension = FileNameRules.canonicalExtension(parts.extension());
        boolean autoFixEligible = destFile.isDirectory() || strict;
        InvalidNameResolver nameResolver = autoFixEligible ? new InvalidNameResolver(1) : null;
        String prefill = parts.baseName();
        while (true) {
            String hint = hasExt
                    ? L10N.t("plugin.photon.resourcemenu.overwrite.rename.message", extension)
                    : L10N.t("plugin.photon.resourcemenu.overwrite.rename.message.folder");
            String newName = MenuDialogs.ask(parent,
                    hint + "\n" + L10N.t("plugin.photon.resourcemenu.rename.current.name") + ": " + destFile.getName(), prefill);
            if (newName == null) return null;
            if (newName.isEmpty()) {
                MenuDialogs.error(parent, L10N.t("plugin.photon.resourcemenu.rename.empty.name.error"));
                prefill = newName;
                continue;
            }
            if (autoFixEligible) {
                newName = nameResolver.resolve(parent, newName, strict);
                if (newName == null) continue;
            } else if (!FileNameRules.isValidFileName(newName)) {
                MenuDialogs.error(parent, L10N.t("plugin.photon.resourcemenu.rename.invalid.chars.error"));
                prefill = newName;
                continue;
            }
            File candidate = new File(destFile.getParentFile(), newName + extension);
            if (candidate.exists()) {
                MenuDialogs.error(parent, L10N.t("plugin.photon.resourcemenu.overwrite.rename.still.conflicts", candidate.getName()));
                prefill = newName;
                continue;
            }
            return candidate;
        }
    }

    public ConflictResolution resolve(Component parent, File destFile) {
        if (!destFile.exists()) return ConflictResolution.proceed(destFile);
        if (globalDecision != null) {
            return globalDecision == ConflictResolution.Action.PROCEED
                    ? ConflictResolution.proceed(renameAll ? recordAutoRename(destFile) : destFile)
                    : ConflictResolution.skip();
        }

        String replace = L10N.t("plugin.photon.resourcemenu.overwrite.replace");
        String rename = L10N.t("plugin.photon.resourcemenu.overwrite.rename");
        String cancel = L10N.t("plugin.photon.resourcemenu.operation.cancel.button");
        Object[] options = allowSkip
                ? new Object[]{replace, rename, L10N.t("plugin.photon.resourcemenu.overwrite.skip"), cancel}
                : new Object[]{replace, rename, cancel};
        String message = L10N.t("plugin.photon.resourcemenu.overwrite.message") + "\n[" + destFile.getName() + "]";

        while (true) {
            ApplyAllPrompt.Answer answer = ApplyAllPrompt.ask(parent, L10N.t("common.confirmation"), message, options, showApplyAll);
            int choice = answer.option();
            boolean applyToAll = answer.applyToAll();
            if (choice == JOptionPane.CLOSED_OPTION) {
                cancelled = true;
                return ConflictResolution.cancel();
            }
            if (choice == 1) {
                if (applyToAll) {
                    globalDecision = ConflictResolution.Action.PROCEED;
                    renameAll = true;
                    return ConflictResolution.proceed(recordAutoRename(destFile));
                }
                File renamed = promptRenameOnConflict(parent, destFile);
                if (renamed == null) continue;
                return ConflictResolution.proceed(renamed);
            }
            if (allowSkip && choice == 2) {
                if (applyToAll) globalDecision = ConflictResolution.Action.SKIP;
                return ConflictResolution.skip();
            }
            if (choice != 0) {
                cancelled = true;
                return ConflictResolution.cancel();
            }
            if (applyToAll) globalDecision = ConflictResolution.Action.PROCEED;
            return ConflictResolution.proceed(destFile);
        }
    }

    private File recordAutoRename(File destFile) {
        File candidate = generateAutoRenameCandidate(destFile);
        noteAutoRename(destFile.getName(), candidate.getName());
        return candidate;
    }

    public void noteAutoRename(String originalName, String finalName) {
        autoRenamedNames.add(originalName + " \u2192 " + finalName);
    }

    public boolean wasCancelled() {
        return cancelled;
    }
}
