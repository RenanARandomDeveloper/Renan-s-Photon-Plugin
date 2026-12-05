package net.renan.photonplugin.ui.browser.virtual;

import net.mcreator.ui.MCreator;
import net.renan.photonplugin.ui.browser.dialogs.UsagesResultDialog.UsageGroup;

import java.io.File;
import java.util.List;
import java.util.function.BiConsumer;

public record VirtualResourceProfile(String extension, String iconKey, String resourceLabel,
                                     BiConsumer<File, List<File>> added, BiConsumer<File, List<File>> removed,
                                     Renamer renamed, boolean fileNameIsCodeKey, UsageTexts usageTexts,
                                     UsageFinder usages) {

    public void entriesAdded(File workspaceFolder, List<File> files) {
        added.accept(workspaceFolder, files);
    }

    public void entriesRemoved(File workspaceFolder, List<File> files) {
        removed.accept(workspaceFolder, files);
    }

    public void entryRenamed(File workspaceFolder, File oldFile, File newFile) {
        renamed.rename(workspaceFolder, oldFile, newFile);
    }

    public String defaultRootName() {
        return extension.startsWith(".") ? extension.substring(1) : extension;
    }

    public String storeFileName() {
        return defaultRootName() + "_virtual_folders.json";
    }

    @FunctionalInterface
    public interface Renamer {
        void rename(File workspaceFolder, File oldFile, File newFile);
    }

    // One group per file (or per pack); the ones nothing uses have an empty usedBy
    @FunctionalInterface
    public interface UsageFinder {
        List<UsageGroup> find(MCreator mcreator, List<File> files);
    }

    // The translation keys of the usages search: the button, the message when nothing is selected and the dialog title
    public record UsageTexts(String buttonKey, String noSelectionKey, String titleKey) {
    }
}