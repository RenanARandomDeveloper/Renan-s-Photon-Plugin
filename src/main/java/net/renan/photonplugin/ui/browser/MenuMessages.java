package net.renan.photonplugin.ui.browser;

import net.mcreator.ui.init.L10N;

import java.io.File;
import java.nio.file.FileSystemException;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

public final class MenuMessages {

    private static final int PREVIEW_LIMIT = 10;
    private static final String FOLDER_ICON = "\uD83D\uDCC2 ";

    private MenuMessages() {
    }

    public static String tOr(String key, String fallback, Object... args) {
        String value;
        try {
            value = L10N.t(key, args);
        } catch (RuntimeException ex) {
            value = null;
        }
        if (value == null || value.isBlank() || value.equals(key) || value.equals("!" + key + "!")) {
            return args == null || args.length == 0 ? fallback : java.text.MessageFormat.format(fallback, args);
        }
        return value;
    }

    private static String andMore() {
        return "\n  " + tOr("plugin.photon.resourcemenu.and.more", "... and more");
    }

    public static StringBuilder appendPreview(StringBuilder sb, List<String> lines) {
        int shown = Math.min(lines.size(), PREVIEW_LIMIT);
        for (int i = 0; i < shown; i++) {
            sb.append('\n').append(lines.get(i));
        }
        return lines.size() > shown ? sb.append(andMore()) : sb;
    }

    public static String failureLine(String name, Throwable failure) {
        String reason = failure instanceof FileSystemException fse ? fse.getReason() : failure.getMessage();
        if (reason == null || reason.isBlank()) reason = failure.getClass().getSimpleName();
        return name + " (" + reason.lines().findFirst().orElse(reason) + ")";
    }

    public static String buildFailureSummary(List<String> failedNames) {
        if (failedNames == null || failedNames.isEmpty()) return "";
        StringBuilder sb = new StringBuilder("\n\n").append(tOr("plugin.photon.resourcemenu.operation.failed.items",
                "{0} item(s) could not be processed:", failedNames.size()));
        return appendPreview(sb, failedNames.stream().map(name -> "    " + name).toList()).toString();
    }

    public static String buildItemLabel(int fileCount, int folderCount) {
        if (fileCount == 0 && folderCount == 0) return "0";
        StringBuilder sb = new StringBuilder();
        if (fileCount > 0) {
            sb.append(fileCount).append(' ').append(fileCount == 1
                    ? L10N.t("plugin.photon.resourcemenu.item.type.file")
                    : L10N.t("plugin.photon.resourcemenu.item.type.files"));
        }
        if (fileCount > 0 && folderCount > 0) {
            sb.append(' ').append(L10N.t("plugin.photon.resourcemenu.and")).append(' ');
        }
        if (folderCount > 0) {
            sb.append(folderCount).append(' ').append(folderCount == 1
                    ? L10N.t("plugin.photon.resourcemenu.item.type.folder")
                    : L10N.t("plugin.photon.resourcemenu.item.type.folders"));
        }
        return sb.toString();
    }

    public static String summary(int fileCount, int folderCount, String doneKey) {
        return buildItemLabel(fileCount, folderCount) + " " + L10N.t(doneKey);
    }

    // "<summary> -> "<folder>"", for the actions that put items into a folder
    public static String into(String summary, String folderName) {
        return summary + " \u2192 \"" + folderName + "\"";
    }

    // getMessage() is null for many exceptions, which would show up as "null" in a dialog
    public static String messageOf(Throwable failure) {
        return Objects.requireNonNullElse(failure.getMessage(), failure.getClass().getSimpleName());
    }

    public static String buildDeleteConfirmationMessage(BrowserPanel browser, List<File> fileTargets, List<File> folderTargets) {
        StringBuilder msgBuilder = new StringBuilder();
        if (fileTargets.size() == 1) {
            msgBuilder.append(L10N.t("plugin.photon.resourcemenu.delete.confirm.single.file", fileTargets.get(0).getName()));
        } else {
            msgBuilder.append(L10N.t("plugin.photon.resourcemenu.delete.confirm.multiple.files", fileTargets.size()));
            appendPreview(msgBuilder, fileTargets.stream().map(file -> "    " + file.getName()).toList());
        }
        if (!folderTargets.isEmpty()) {
            msgBuilder.append("\n\n").append(L10N.t("plugin.photon.resourcemenu.delete.folders.also.selected", folderTargets.size())).append(":");
            appendPreview(msgBuilder, folderTargets.stream()
                    .map(folder -> "    " + FOLDER_ICON + browser.getFolderName(folder) + "/").toList());
        }
        return msgBuilder.toString();
    }

    public static String buildFolderContentsPreviewMessage(String progressPrefix, String folderLabel, List<File> contents) {
        StringBuilder folderMsg = new StringBuilder(
                progressPrefix + L10N.t(
                        "plugin.photon.resourcemenu.delete.folder.nonempty.question",
                        folderLabel, contents.size()));

        List<String> lines = contents.stream()
                .map(child -> {
                    boolean directory = child.isDirectory();
                    return new PreviewEntry(directory, child.getName().toLowerCase(Locale.ROOT),
                            directory ? "  " + FOLDER_ICON + child.getName() + "/" : "    " + child.getName());
                })
                .sorted(Comparator.comparing((PreviewEntry entry) -> !entry.directory()).thenComparing(PreviewEntry::sortKey))
                .map(PreviewEntry::line)
                .toList();
        return appendPreview(folderMsg, lines).toString();
    }

    private record PreviewEntry(boolean directory, String sortKey, String line) {
    }
}
