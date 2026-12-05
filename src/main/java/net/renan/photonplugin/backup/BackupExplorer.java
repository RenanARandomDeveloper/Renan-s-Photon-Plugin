package net.renan.photonplugin.backup;

import net.mcreator.ui.init.L10N;
import net.renan.photonplugin.io.FailureReason;
import net.renan.photonplugin.io.PhotonLog;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static java.nio.file.FileVisitResult.CONTINUE;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

// Browse a backup (a .zip or a day folder) and restore only the entries the user picks, merging them into the live folders.
// Restoring is two-phase: plan() decides everything (including every conflict, by asking the handler) without touching the disk,
// then execute() writes each file through a temp file and an atomic move. Cancelling during plan() changes nothing.
public final class BackupExplorer {
    private static final int MAX_ERRORS = 5;
    // Backups are produced by this plugin, so no legitimate path comes close to this length. Listing builds one string
    // per ancestor of each entry, so the cost of a single entry grows quadratically with its depth.
    private static final int MAX_PATH_LENGTH = 1024;

    private BackupExplorer() {
    }

    // Every file and folder of the backup, folders implied by file paths included, parents always before their children.
    public static List<Entry> list(File backup) throws IOException {
        try (Source source = Source.of(backup)) {
            Map<String, Entry> entries = new TreeMap<>();
            for (Entry raw : source.entries()) {
                if (!safe(raw.path())) continue;
                entries.putIfAbsent(raw.path(), raw);
                // Walks up only until a folder that is already known (everything above it is known too). A folder always
                // wins over a file with the same name, so a file never ends up with children in the tree.
                for (int slash = raw.path().lastIndexOf('/'); slash > 0; slash = raw.path().lastIndexOf('/', slash - 1)) {
                    String parent = raw.path().substring(0, slash);
                    if (entries.get(parent) instanceof Entry known && known.directory()) break;
                    entries.put(parent, new Entry(parent, true, 0));
                }
            }
            return List.copyOf(entries.values());
        }
    }

    // Phase 1: maps each selected entry to its place in the workspace and asks about every file that is already there.
    static Plan plan(File backup, Collection<String> selected, List<Path> roots, ConflictHandler handler) throws IOException {
        Map<String, Path> liveRoots = new HashMap<>();
        for (Path root : roots) {
            liveRoots.put(root.getFileName().toString(),
                    Files.isDirectory(root) ? root.toRealPath() : root.toAbsolutePath().normalize());
        }
        Map<String, Entry> available = new HashMap<>();
        list(backup).forEach(entry -> available.put(entry.path(), entry));

        Tally tally = new Tally();
        List<Item> items = new ArrayList<>();
        List<Item> conflicts = new ArrayList<>();
        for (String path : new TreeSet<>(selected)) {
            Entry entry = available.get(path);
            int slash = path.indexOf('/');
            Path root = entry == null ? null : liveRoots.get(topLevel(path));
            Path target = root == null ? null : resolve(root, slash < 0 ? "" : path.substring(slash + 1));
            String problem = entry == null ? L10N.t("plugin.photon.workspacemenu.backup.explore.reason.not_in_backup") : root == null ? L10N.t("plugin.photon.workspacemenu.backup.explore.reason.not_watched")
                    : target == null ? L10N.t("plugin.photon.workspacemenu.backup.explore.reason.invalid_name") : null;
            if (problem != null) {
                tally.fail(path, new IOException(problem));
            } else if (entry.directory() || !Files.exists(target, NOFOLLOW_LINKS)) {
                items.add(new Item(entry, root, target, Mode.NEW));
            } else if (Files.isDirectory(target, NOFOLLOW_LINKS)) { // a folder where the file should go: never replaced
                items.add(new Item(entry, root, target, Mode.KEEP_BOTH));
            } else {
                conflicts.add(new Item(entry, root, target, Mode.REPLACE));
            }
        }

        for (Item conflict : conflicts) {
            switch (handler.decide(conflict.entry().path(), conflicts.size())) {
                case CANCEL -> {
                    return new Plan(backup, List.of(), tally, true);
                }
                case SKIP -> tally.skipped++;
                case REPLACE -> items.add(conflict);
                case KEEP_BOTH ->
                        items.add(new Item(conflict.entry(), conflict.root(), conflict.target(), Mode.KEEP_BOTH));
            }
        }
        return new Plan(backup, items, tally, false);
    }

    // Phase 2: a failure in one entry is reported and does not stop the others.
    static Result execute(Plan plan) throws IOException {
        Tally tally = plan.tally();
        Folders folders = new Folders();
        try (Source source = Source.of(plan.backup())) {
            for (Item item : plan.items()) {
                try {
                    restore(source, item, tally, folders);
                } catch (IOException | RuntimeException e) {
                    tally.fail(item.entry().path(), e);
                }
            }
        }
        PhotonLog.info("Restored %d file(s) from %s (%d renamed, %d skipped, %d failed)", tally.restored,
                plan.backup().getAbsolutePath(), tally.renamed, tally.skipped, tally.failed);
        return tally.result();
    }

    private static void restore(Source source, Item item, Tally tally, Folders folders) throws IOException {
        Path target = item.target();
        folders.ensure(item.root(), item.entry().directory() ? target : target.getParent());
        if (item.entry().directory()) return;

        Path destination = item.mode() == Mode.REPLACE || !Files.exists(target, NOFOLLOW_LINKS) ? target : unique(target);
        // Named like the browser's own copy temporaries (TemporaryArtifacts.COPY_PATTERN): its listings hide it, and its
        // recovery deletes it once it is an hour old if a crash left it behind.
        Path temp = destination.resolveSibling(".photon_copy_tmp_" + System.nanoTime() + "_0");
        try (InputStream in = source.open(item.entry().path())) {
            Files.copy(in, temp);
            FileTreeUtils.moveUnlocking(temp, destination);
        } catch (IOException | RuntimeException e) {
            try {
                Files.deleteIfExists(temp);
            } catch (IOException suppressed) {
                e.addSuppressed(suppressed);
            }
            throw e;
        }
        tally.restored++;
        if (!destination.equals(target)) tally.renamed++;
    }

    // "name.ext" becomes "name_restored.ext", then "name_restored_2.ext"...: only characters that are valid in every
    // kind of Photon resource name (lowercase letters, digits, '_', '-', '.') are added.
    private static Path unique(Path target) {
        String name = target.getFileName().toString();
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String extension = dot > 0 ? name.substring(dot) : "";
        Path candidate = target;
        for (int attempt = 1; Files.exists(candidate, NOFOLLOW_LINKS); attempt++) {
            candidate = target.resolveSibling(base + "_restored" + (attempt > 1 ? "_" + attempt : "") + extension);
        }
        return candidate;
    }

    // Returns null when the path escapes the root (zip-slip) or is not a valid name on this OS.
    private static Path resolve(Path root, String relative) {
        try {
            Path target = relative.isEmpty() ? root : root.resolve(relative).normalize();
            return target.startsWith(root) ? target : null;
        } catch (InvalidPathException e) {
            return null;
        }
    }

    // Rejects names that could point outside the backup: empty, "." or ".." segments, backslashes, NULs.
    private static boolean safe(String path) {
        return !path.isEmpty() && path.length() <= MAX_PATH_LENGTH && path.indexOf('\\') < 0 && path.indexOf('\0') < 0
                && Arrays.stream(path.split("/", -1)).noneMatch(part -> part.isEmpty() || part.equals(".") || part.equals(".."));
    }

    private static String topLevel(String path) {
        int slash = path.indexOf('/');
        return slash < 0 ? path : path.substring(0, slash);
    }

    // A day folder is compressed into a .zip (and deleted) once the day is over, which can happen while the user is still
    // browsing it or answering questions; the content is the same, so the zip is used instead.
    static File resolve(File backup) throws IOException {
        if (backup.exists()) return backup;
        File zip = new File(backup.getPath() + ".zip");
        if (!BackupNaming.isZip(backup.getName()) && zip.isFile()) return zip;
        throw new IOException(L10N.t("plugin.photon.workspacemenu.backup.error.backup_not_found", backup));
    }

    public enum Decision {REPLACE, KEEP_BOTH, SKIP, CANCEL}

    enum Mode {NEW, REPLACE, KEEP_BOTH}

    // Asked once per file that already exists in the workspace; totalConflicts lets the UI offer "apply to all".
    @FunctionalInterface
    public interface ConflictHandler {
        Decision decide(String path, int totalConflicts);
    }

    private sealed interface Source extends AutoCloseable {
        static Source of(File backup) throws IOException {
            File current = resolve(backup);
            return current.isDirectory() ? new DirSource(current.toPath()) : new ZipSource(new ZipFile(current));
        }

        List<Entry> entries() throws IOException;

        InputStream open(String path) throws IOException;

        @Override
        default void close() throws IOException {
        }
    }

    public record Entry(String path, boolean directory, long size) {
    }

    public record Result(int restored, int renamed, int skipped, int failed, List<String> errors, boolean cancelled) {
        static final Result CANCELLED = new Result(0, 0, 0, 0, List.of(), true);
    }

    record Item(Entry entry, Path root, Path target, Mode mode) {
    }

    record Plan(File backup, List<Item> items, Tally tally, boolean cancelled) {
        // Names of the watched folders that have a file about to be replaced: the only ones worth a safety snapshot.
        List<String> replacedRoots() {
            return items.stream().filter(item -> item.mode() == Mode.REPLACE)
                    .map(item -> topLevel(item.entry().path())).distinct().toList();
        }
    }

    // Remembers which folders are already known to be inside their watched folder, so each is checked once and not once per file.
    private static final class Folders {
        private final Map<Path, Path> realRoots = new HashMap<>();
        private final Set<Path> verified = new HashSet<>();

        // Creates the folder only after checking that no link on the way leads out of the watched folder, so nothing is
        // created outside it either (the file write itself is then safe: its parent is this folder).
        void ensure(Path root, Path folder) throws IOException {
            if (verified.contains(folder)) return;
            Path realRoot = realRoots.get(root);
            if (realRoot == null) {
                realRoot = (Files.isDirectory(root) ? root : Files.createDirectories(root)).toRealPath();
                realRoots.put(root, realRoot);
            }
            Path existing = folder;
            while (!Files.exists(existing)) existing = existing.getParent();
            if (!existing.toRealPath().startsWith(realRoot))
                throw new IOException(L10N.t("plugin.photon.workspacemenu.backup.explore.reason.outside_root"));
            if (!Files.isDirectory(folder)) Files.createDirectories(folder);
            verified.add(folder);
        }
    }

    static final class Tally {
        private final List<String> errors = new ArrayList<>();
        private int restored, renamed, skipped, failed;

        void fail(String path, Exception cause) {
            failed++;
            if (errors.size() >= MAX_ERRORS)
                return; // the rest is only counted, so a broken folder doesn't flood the log
            String reason = FailureReason.of(cause);
            PhotonLog.warn("Could not restore '%s': %s", path, reason);
            errors.add(path + ": " + reason);
        }

        Result result() {
            return new Result(restored, renamed, skipped, failed, List.copyOf(errors), false);
        }
    }

    private record ZipSource(ZipFile zip) implements Source {
        @Override
        public List<Entry> entries() {
            return zip.stream().map(entry -> {
                String name = entry.getName();
                return new Entry(entry.isDirectory() ? name.substring(0, name.length() - 1) : name,
                        entry.isDirectory(), Math.max(0, entry.getSize()));
            }).toList();
        }

        @Override
        public InputStream open(String path) throws IOException {
            ZipEntry entry = zip.getEntry(path);
            if (entry == null) throw new NoSuchFileException(path);
            return zip.getInputStream(entry);
        }

        @Override
        public void close() throws IOException {
            zip.close();
        }
    }

    private record DirSource(Path dir) implements Source {
        @Override
        public List<Entry> entries() throws IOException {
            List<Entry> entries = new ArrayList<>();
            Files.walkFileTree(dir, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path folder, BasicFileAttributes attrs) {
                    if (!folder.equals(dir)) entries.add(new Entry(name(folder), true, 0));
                    return CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    if (attrs.isRegularFile()) entries.add(new Entry(name(file), false, attrs.size()));
                    return CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException exc) {
                    return CONTINUE;
                }
            });
            return entries;
        }

        @Override
        public InputStream open(String path) throws IOException {
            return Files.newInputStream(dir.resolve(path), NOFOLLOW_LINKS);
        }

        private String name(Path path) {
            return dir.relativize(path).toString().replace(File.separatorChar, '/');
        }
    }
}
