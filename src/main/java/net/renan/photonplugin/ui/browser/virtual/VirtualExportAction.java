package net.renan.photonplugin.ui.browser.virtual;

import net.mcreator.ui.MCreator;
import net.mcreator.ui.init.L10N;
import net.renan.photonplugin.ui.browser.action.Batch;
import net.renan.photonplugin.ui.browser.action.ExportAction;
import net.renan.photonplugin.ui.browser.fs.FileOps;

import javax.swing.*;
import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.Map;

public final class VirtualExportAction {

    private VirtualExportAction() {
    }

    public static JButton build(MCreator mcreator, VirtualBrowserPanel browser) {
        VirtualFolderStore store = browser.getStore();
        return ExportAction.buildExportButton(mcreator, browser, new ExportAction.Folders(
                browser::getSelectedVirtualFolders, browser::getFolderName,
                folder -> {
                    Snapshot snapshot = new Snapshot(browser.getFolderName(folder), store.snapshotSubtree(folder));
                    return (batch, dest) -> exportFolder(batch, snapshot, dest);
                },
                "Failed to export selected " + browser.getProfile().resourceLabel() + " resources"));
    }

    private static void exportFolder(Batch batch, Snapshot snapshot, File dest) {
        File target = new File(dest, snapshot.name());
        if (target.exists()) {
            target = batch.resolve(target);
            if (target == null) return;
        }
        exportInto(batch, snapshot, target);
    }

    private static void exportInto(Batch batch, Snapshot snapshot, File target) {
        if (snapshot.subtree().values().stream().flatMap(List::stream).anyMatch(file -> FileOps.isInside(file, target))) {
            batch.failed.add(snapshot.name() + " (destination folder contains files being exported)");
            return;
        }
        ExportAction.replaceFolder(batch, snapshot.name(), "Failed to export folder '" + snapshot.name() + "'", target,
                () -> exportSubtree(target, snapshot.subtree()));
    }

    private static void exportSubtree(File destRoot, Map<String, List<File>> subtree) throws IOException {
        for (Map.Entry<String, List<File>> branch : subtree.entrySet()) {
            String relative = branch.getKey();
            File targetDir = relative.isEmpty() ? destRoot : new File(destRoot, relative.replace(VirtualFolderStore.SEP, File.separator));
            if (!targetDir.exists() && !targetDir.mkdirs()) {
                throw new IOException(L10N.t("plugin.photon.resourcemenu.error.create.dir", targetDir.getAbsolutePath()));
            }
            for (File file : branch.getValue()) {
                FileOps.copyReplacing(file, new File(targetDir, file.getName()));
            }
        }
    }

    private record Snapshot(String name, Map<String, List<File>> subtree) {
    }
}