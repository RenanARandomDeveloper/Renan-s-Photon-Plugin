package net.renan.photonplugin.blockly.effectlist;

import net.renan.photonplugin.io.PhotonLog;

import java.io.File;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

import static java.util.Collections.singletonList;

public final class FXListManager {

    public static final String FX_EXTENSION = FXFileSource.EXTENSION;
    public static final String FXPACK_EXTENSION = FXPackSource.EXTENSION;

    private static final String FX_DIR = "src/main/resources/assets/photon/fx";
    private static final String FXPACK_DIR = "src/main/resources/assets/photon/fxpacks";
    // Case-insensitive alphabetical order, with natural order as a tie-breaker so the result is deterministic.
    private static final Comparator<String> ORDER = String.CASE_INSENSITIVE_ORDER.thenComparing(Comparator.naturalOrder());

    private static final FXFileSource FILES = new FXFileSource();
    private static final FXPackSource PACKS = new FXPackSource();
    private static final List<FXSource<?>> SOURCES = List.of(FILES, PACKS);
    // Final list per workspace (all sources, deduplicated, sorted). Only rebuilt when a source changes.
    private static final Map<Path, List<String>> ENTRIES = new ConcurrentHashMap<>();

    private FXListManager() {
    }

    // Returns an immutable, sorted list. Empty if the workspace is invalid or hasn't been initialized yet.
    public static List<String> getEntries(File workspaceRoot) {
        Path workspace = FXSource.normalize(workspaceRoot);
        return workspace == null ? List.of() : entriesOf(workspace);
    }

    public static void dispose(File workspaceRoot) {
        Path workspace = FXSource.normalize(workspaceRoot);
        if (workspace == null) return;
        SOURCES.forEach(source -> source.dispose(workspace));
        ENTRIES.remove(workspace);
    }

    // The overloads let you pass custom folders. Without them the default workspace paths are used.
    public static void initialize(File workspaceRoot) {
        initialize(workspaceRoot, resolve(workspaceRoot, FX_DIR));
    }

    public static void initialize(File workspaceRoot, File fxDir) {
        initialize(workspaceRoot, fxDir, resolve(workspaceRoot, FXPACK_DIR));
    }

    public static void initialize(File workspaceRoot, File fxDir, File fxPackDir) {
        if (workspaceRoot == null) {
            PhotonLog.error("Cannot initialize FXListManager: workspaceRoot is null.");
            return;
        }
        syncFxDir(workspaceRoot, fxDir);
        syncFxPackDir(workspaceRoot, fxPackDir);
        PhotonLog.info("FXListManager initialized with %d entries.", getEntries(workspaceRoot).size());
    }

    public static void syncFxDir(File workspaceRoot, File fxDir) {
        mutate(workspaceRoot, "fx dir", workspace -> FILES.sync(workspace, fxDir));
    }

    public static void addEntry(File workspaceRoot, File file) {
        addEntries(workspaceRoot, singletonList(file));
    }

    public static void addEntries(File workspaceRoot, List<File> files) {
        mutate(workspaceRoot, "add fx", workspace -> FILES.add(workspace, files));
    }

    public static void removeEntry(File workspaceRoot, File file) {
        removeEntries(workspaceRoot, singletonList(file));
    }

    public static void removeEntries(File workspaceRoot, List<File> files) {
        mutate(workspaceRoot, "remove fx", workspace -> FILES.remove(workspace, files));
    }

    public static void renameEntry(File workspaceRoot, File oldFile, File newFile) {
        mutate(workspaceRoot, "rename fx", workspace -> FILES.rename(workspace, oldFile, newFile));
    }

    public static void syncFxPackDir(File workspaceRoot, File fxPackDir) {
        mutate(workspaceRoot, "fx packs", workspace -> PACKS.sync(workspace, fxPackDir));
    }

    public static void addFxPackEntry(File workspaceRoot, File file) {
        addFxPackEntries(workspaceRoot, singletonList(file));
    }

    public static void addFxPackEntries(File workspaceRoot, List<File> files) {
        mutate(workspaceRoot, "add fx packs", workspace -> PACKS.add(workspace, files));
    }

    public static void removeFxPackEntry(File workspaceRoot, File file) {
        removeFxPackEntries(workspaceRoot, singletonList(file));
    }

    public static void removeFxPackEntries(File workspaceRoot, List<File> files) {
        mutate(workspaceRoot, "remove fx packs", workspace -> PACKS.remove(workspace, files));
    }

    public static void renameFxPackEntry(File workspaceRoot, File oldFile, File newFile) {
        mutate(workspaceRoot, "rename fx pack", workspace -> PACKS.rename(workspace, oldFile, newFile));
    }

    // Applies the change to the source and, only if it actually changed the state, rebuilds the list and logs the difference.
    private static void mutate(File workspaceRoot, String what, Predicate<Path> change) {
        Path workspace = FXSource.normalize(workspaceRoot);
        if (workspace == null) {
            PhotonLog.warn("FXListManager called with a null workspace root; ignoring '%s'.", what);
            return;
        }
        int before = entriesOf(workspace).size();
        if (!change.test(workspace)) return;
        int after = refresh(workspace).size();
        PhotonLog.info("FX list updated (%s): %d entries (%+d).", what, after, after - before);
    }

    private static List<String> refresh(Path workspace) {
        return ENTRIES.compute(workspace, (key, previous) -> SOURCES.stream()
                .flatMap(source -> source.entries(workspace))
                .distinct()
                .sorted(ORDER)
                .toList());
    }

    private static List<String> entriesOf(Path workspace) {
        return ENTRIES.getOrDefault(workspace, List.of());
    }

    private static File resolve(File root, String relative) {
        return root == null ? null : new File(root, relative);
    }
}