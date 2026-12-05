package net.renan.photonplugin.ui.browser.conflict;

import net.renan.photonplugin.io.PhotonLog;
import net.renan.photonplugin.ui.browser.MenuMessages;
import net.renan.photonplugin.ui.browser.fs.FileOps;
import net.renan.photonplugin.ui.browser.naming.FileNameRules;
import net.renan.photonplugin.ui.browser.naming.InvalidNameResolver;

import java.awt.*;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

public class ImportBatch {

    private final Component parent;
    private final List<File> sources;
    private final File targetDir;
    private final Predicate<File> strictName;
    private final InvalidNameResolver nameResolver;
    private final BulkConflictResolver conflictResolver;
    private final List<File> imported = new ArrayList<>();
    private final List<String> failed = new ArrayList<>();

    public ImportBatch(Component parent, List<File> sources, File targetDir, Predicate<File> strictName) {
        this.parent = parent;
        this.sources = List.copyOf(sources);
        this.targetDir = targetDir;
        this.strictName = strictName;
        this.nameResolver = new InvalidNameResolver((int) sources.stream()
                .filter(src -> strictName.test(src) && !FileNameRules.isValidStrictFileName(src.getName()))
                .count());
        this.conflictResolver = new BulkConflictResolver(BulkConflictResolver.countConflicts(sources, targetDir), sources.size() >= 2);
    }

    // Runs before the name gets resolved; returning false skips this source.
    protected boolean prepare(File source) {
        return true;
    }

    protected void copy(File source, File target) throws IOException {
        FileOps.copyReplacing(source, target);
    }

    public void run() {
        for (File source : sources) {
            try {
                if (!prepare(source)) continue;
                String fileName = source.getName();
                if (strictName.test(source)) {
                    fileName = nameResolver.resolve(parent, fileName);
                    if (fileName == null) continue;
                }
                ConflictResolution resolution = conflictResolver.resolve(parent, new File(targetDir, fileName));
                if (resolution.action() == ConflictResolution.Action.CANCEL) break;
                if (resolution.action() == ConflictResolution.Action.SKIP) continue;
                copy(source, resolution.targetFile());
                imported.add(resolution.targetFile());
            } catch (IOException | RuntimeException ex) {
                PhotonLog.error("Failed to import '%s' into '%s'", source.getAbsolutePath(), targetDir.getAbsolutePath(), ex);
                failed.add(MenuMessages.failureLine(source.getName(), ex));
            }
        }
    }

    public List<File> imported() {
        return imported;
    }

    public List<String> failed() {
        return failed;
    }

    public String autoRenameNotice() {
        return BulkConflictResolver.autoRenameNotice(conflictResolver);
    }
}
