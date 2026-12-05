package net.renan.photonplugin.ui.browser.transfer;

import net.renan.photonplugin.ui.browser.BrowserPanel;
import net.renan.photonplugin.ui.browser.MenuMessages;
import net.renan.photonplugin.ui.browser.component.EdtSupport;
import net.renan.photonplugin.ui.browser.conflict.BulkConflictResolver;
import net.renan.photonplugin.ui.browser.conflict.ConflictResolution;
import net.renan.photonplugin.ui.browser.conflict.ImportBatch;
import net.renan.photonplugin.ui.browser.dialogs.MenuDialogs;
import net.renan.photonplugin.ui.browser.fs.FileOps;
import net.renan.photonplugin.ui.browser.naming.FileNameParts;
import net.renan.photonplugin.ui.browser.naming.FileNameRules;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;

public final class TransferOperations {

    private final BrowserPanel owner;
    private final List<String> moveFailures = new CopyOnWriteArrayList<>();

    public TransferOperations(BrowserPanel owner) {
        this.owner = owner;
    }

    public int move(List<File> filesToMove, File destDir, BulkConflictResolver resolver, BiConsumer<File, File> postMoveHook) {
        if (destDir == null || !destDir.isDirectory()) return 0;
        String destAbs = destDir.getAbsolutePath();
        int count = 0;
        for (File f : filesToMove) {
            if (f == null || !f.exists()) continue;
            if (f.getParentFile() != null && f.getParentFile().getAbsolutePath().equals(destAbs)) continue;
            File dest = new File(destDir, f.getName());
            if (f.isDirectory() && (destAbs.equals(f.getAbsolutePath()) || FileOps.isInside(destDir, f))) continue;
            if (dest.exists()) {
                ConflictResolution resolution = resolver.resolve(owner, dest);
                if (resolution.action() == ConflictResolution.Action.CANCEL) break;
                if (resolution.action() == ConflictResolution.Action.SKIP) continue;
                dest = resolution.targetFile();
            }
            if (FileOps.replaceMove(f, dest)) {
                count++;
                if (postMoveHook != null) postMoveHook.accept(f, dest);
            } else {
                moveFailures.add(f.getName());
            }
        }
        return count;
    }

    public void moveWithFeedback(List<File> filesToMove, File destDir) {
        if (filesToMove == null || filesToMove.isEmpty() || destDir == null) return;

        List<File> files = new ArrayList<>();
        List<File> folders = new ArrayList<>();
        for (File f : filesToMove) {
            if (owner.isFolderItem(f)) folders.add(f);
            else if (owner.isFileItem(f)) files.add(f);
        }

        if (files.isEmpty() && folders.isEmpty()) return;
        int conflictCount = BulkConflictResolver.countConflicts(files, destDir)
                + BulkConflictResolver.countConflicts(folders, destDir);
        BulkConflictResolver resolver = new BulkConflictResolver(conflictCount);
        int[] counts = new int[2];
        moveFailures.clear();

        owner.beginInternalMutation();
        EdtSupport.runFileTaskInBackground(owner, () -> {
            counts[0] = files.isEmpty() ? 0 : owner.performMove(files, destDir, resolver);
            counts[1] = (folders.isEmpty() || resolver.wasCancelled())
                    ? 0 : owner.performMove(folders, destDir, resolver);
        }, () -> {
            try {
                String failures = MenuMessages.buildFailureSummary(moveFailures);
                if (counts[0] + counts[1] > 0) {
                    owner.refresh();
                    MenuDialogs.info(owner, MenuMessages.into(
                            MenuMessages.summary(counts[0], counts[1], "plugin.photon.resourcemenu.action.moved"),
                            owner.getFolderName(destDir)) + BulkConflictResolver.autoRenameNotice(resolver) + failures);
                } else if (!moveFailures.isEmpty()) {
                    MenuDialogs.error(owner, failures.trim());
                } else if (resolver.wasCancelled()) {
                    MenuDialogs.canceled(owner);
                }
            } finally {
                owner.endInternalMutation();
            }
        });
    }

    public void importDropped(List<File> dropped, File destDir) {
        File targetDir = owner.externalImportTarget(destDir);
        if (dropped == null || targetDir == null) return;

        List<File> sources = new ArrayList<>();
        for (File f : dropped) {
            if (f != null && f.isFile() && owner.matchesDisplayExtension(f)) sources.add(f);
        }
        if (sources.isEmpty()) {
            MenuDialogs.info(owner, MenuMessages.tOr("plugin.photon.resourcemenu.drop.unsupported",
                    "Only files supported by this menu can be dropped here. Use the Import button for other files."));
            return;
        }

        owner.runImport(owner, new ImportBatch(owner, sources, targetDir,
                        source -> FileNameRules.requiresStrictNaming(FileNameParts.of(source).extension())),
                imported -> owner.afterExternalImport(imported, destDir),
                (imported, suffix) -> MenuMessages.summary(imported.size(), 0, "plugin.photon.resourcemenu.action.imported") + suffix);
    }
}
