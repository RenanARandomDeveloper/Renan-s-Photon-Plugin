package net.renan.photonplugin.ui.browser.naming;

import net.mcreator.ui.init.L10N;
import net.renan.photonplugin.ui.browser.component.EdtSupport;
import net.renan.photonplugin.ui.browser.dialogs.ApplyAllPrompt;
import net.renan.photonplugin.ui.browser.dialogs.MenuDialogs;

import java.awt.*;

// Asks the user what to do with each invalid name of an operation: auto-fix, type another name or cancel. "Apply to all"
// remembers the first answer (auto-fix or cancel) for the remaining names. Strict rules apply to the strict-naming
// extensions, loose rules to the rest.
public class InvalidNameResolver {

    private final boolean showApplyAll;
    // The blocking kind is for names fixed in the background (the folder watcher): strict rules, no cancel button and a
    // prompt that can't be dismissed, so it only returns null if the whole operation was aborted
    private final boolean blocking;
    // Set by "apply to all": true fixes every remaining name, false cancels them, null means keep asking
    private Boolean globalAutoFix;

    public InvalidNameResolver(int totalItems) {
        this(totalItems, false);
    }

    private InvalidNameResolver(int totalItems, boolean blocking) {
        this.showApplyAll = ApplyAllPrompt.offeredFor(totalItems);
        this.blocking = blocking;
    }

    public static InvalidNameResolver blocking(int totalItems) {
        return new InvalidNameResolver(totalItems, true);
    }

    private static boolean isValid(String name, boolean strict) {
        return strict ? FileNameRules.isValidStrictFileName(name) : FileNameRules.isValidLooseFileName(name);
    }

    private static String sanitize(String name, boolean strict) {
        return strict ? FileNameRules.sanitizeStrictFileName(name) : FileNameRules.sanitizeLooseFileName(name);
    }

    public String resolve(Component parent, String originalName) {
        return resolve(parent, originalName, null, true);
    }

    public String resolve(Component parent, String originalName, boolean strict) {
        return resolve(parent, originalName, null, strict);
    }

    // Returns a valid name (the original one if it already was), or null if the user cancelled. A non-empty progress
    // text is shown before the messages
    public String resolve(Component parent, String originalName, String progress, boolean strict) {
        String name = originalName;
        String prefix = progress != null && !progress.isEmpty() ? progress + "  " : "";
        while (!isValid(name, strict)) {
            if (Thread.currentThread().isInterrupted()) return null;
            if (globalAutoFix != null) return globalAutoFix ? sanitize(name, strict) : null;

            String suggestion = sanitize(name, strict);
            String message = prefix + invalidNameMessage(name, suggestion, strict);
            Object[] options = blocking
                    ? new Object[]{L10N.t("plugin.photon.resourcemenu.name.auto.fix"),
                    L10N.t("plugin.photon.resourcemenu.name.type.manually")}
                    : new Object[]{L10N.t("plugin.photon.resourcemenu.name.auto.fix"),
                    L10N.t("plugin.photon.resourcemenu.name.type.manually"),
                    L10N.t("plugin.photon.resourcemenu.operation.cancel.button")};
            String title = L10N.t("plugin.photon.resourcemenu.operation.warning");
            ApplyAllPrompt.Answer answer = blocking
                    ? ApplyAllPrompt.askUndismissable(parent, title, message, options, showApplyAll)
                    : ApplyAllPrompt.ask(parent, title, message, options, showApplyAll);

            switch (answer.option()) {
                case 0 -> {
                    if (answer.applyToAll()) globalAutoFix = true;
                    return suggestion;
                }
                case 1 -> {
                    String typed = MenuDialogs.ask(parent, prefix + L10N.t(strict
                            ? "plugin.photon.resourcemenu.name.manual.entry.message"
                            : "plugin.photon.resourcemenu.name.manual.entry.loose.message"), suggestion);
                    // The text prompt was cancelled: back to the options, unless the whole operation was aborted
                    if (typed == null) {
                        if (EdtSupport.isAborted()) return null;
                        continue;
                    }
                    if (typed.isEmpty()) {
                        MenuDialogs.error(parent, prefix + L10N.t("plugin.photon.resourcemenu.rename.empty.name.error"));
                        continue;
                    }
                    name = typed;
                }
                default -> {
                    if (!blocking && answer.applyToAll()) globalAutoFix = false;
                    return null;
                }
            }
        }
        return name;
    }

    private String invalidNameMessage(String name, String suggestion, boolean strict) {
        if (!strict) return FileNameRules.buildInvalidNameMessageLoose(name, suggestion);
        return blocking
                ? FileNameRules.buildInvalidNameMessage("plugin.photon.resourcemenu.name.invalid.chars.blocking.message",
                "plugin.photon.resourcemenu.name.invalid.case.blocking.message", name, suggestion)
                : FileNameRules.buildInvalidNameMessage("plugin.photon.resourcemenu.name.invalid.chars.message",
                "plugin.photon.resourcemenu.name.invalid.case.message", name, suggestion);
    }

    // Strict extensions go through the full resolver. For the others the name is only checked, and an invalid one is
    // rejected with an error and no fix offered
    public String resolveFor(Component parent, String name, String extension, String progress) {
        if (FileNameRules.requiresStrictNaming(extension)) return resolve(parent, name, progress, true);
        if (FileNameRules.isValidFileName(name)) return name;
        MenuDialogs.error(parent, progress + " " + L10N.t("plugin.photon.resourcemenu.rename.invalid.chars.error"));
        return null;
    }
}