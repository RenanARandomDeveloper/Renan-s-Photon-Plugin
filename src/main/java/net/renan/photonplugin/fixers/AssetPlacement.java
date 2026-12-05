package net.renan.photonplugin.fixers;

import net.renan.photonplugin.io.PhotonLog;
import net.renan.photonplugin.io.PhotonWatchService;
import net.renan.photonplugin.io.PhotonWatchService.ChangeKind;

import java.io.File;
import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Predicate;

public final class AssetPlacement {
    private static final Map<Path, AssetPlacement> INSTANCES = new ConcurrentHashMap<>();
    private static final Set<String> OS_JUNK = Set.of(".ds_store", "thumbs.db", "desktop.ini");

    private static final long DEBOUNCE_MS = 400;
    private static final long RETRY_BASE_MS = 500;
    private static final long WATCHDOG_MS = 30_000;
    private static final long STOP_AWAIT_MS = 2_000;
    private static final int MAX_ATTEMPTS = 6;
    private static final int MAX_SUFFIX = 10_000;

    private final Path assetsRoot;
    private final Path fxpacksDir;
    private final Path shadersDir;
    private final List<Path> watchRoots;
    // "flat" folders (nested=false): files go directly inside them, no subfolders
    private final List<Path> flatDirs;
    private final List<Rule> rules;
    private final PhotonWatchService watchService = new PhotonWatchService();
    private final ScheduledThreadPoolExecutor executor;
    private final Map<Path, ScheduledFuture<?>> pending = new ConcurrentHashMap<>(); // at most one scheduled task per path
    private volatile boolean stopped;

    private AssetPlacement(Path root) {
        this.assetsRoot = root.resolve("run/ldlib2/assets");
        this.fxpacksDir = root.resolve("run/photon/fxpacks");
        this.shadersDir = assetsRoot.resolve("ldlib2/shaders/core");
        this.watchRoots = List.of(assetsRoot, fxpacksDir);
        this.rules = List.of(
                new Rule(assetsRoot.resolve("photon/fx"), false, Set.of("fx")),
                new Rule(assetsRoot.resolve("fx_projects"), true, Set.of("fxproj")),
                new Rule(fxpacksDir, false, Set.of("fxpack")),
                new Rule(assetsRoot.resolve("ldlib2/textures"), true, Set.of("png")),
                new Rule(assetsRoot.resolve("ldlib2/resources"), true, Set.of("nbt")),
                new Rule(assetsRoot.resolve("ldlib2/models"), true, Set.of("obj", "mtl", "glb", "gltf", "json")));
        this.flatDirs = rules.stream().filter(r -> !r.nested()).map(Rule::dir).toList();
        this.executor = new ScheduledThreadPoolExecutor(1,
                Thread.ofPlatform().name("Photon-AssetPlacement-" + root.getFileName()).daemon().factory());
        executor.setRemoveOnCancelPolicy(true); // debounce cancels a lot, so don't leave dead tasks sitting in the queue
    }

    // one instance per workspace (keyed by real path); does nothing if one is already running
    public static void startSync(File workspaceRoot) {
        if (workspaceRoot == null) {
            PhotonLog.error("Cannot start AssetPlacement: workspaceRoot is null.");
            return;
        }
        INSTANCES.compute(realPath(workspaceRoot), (root, current) -> {
            if (current != null && current.watchService.isRunning()) return current;
            if (current != null) current.stop(); // watcher died, so drop the old instance
            AssetPlacement fresh = new AssetPlacement(root);
            return fresh.start() ? fresh : null; // null: start() failed (and already cleaned up), so nothing gets registered
        });
    }

    public static void stopSync(File workspaceRoot) {
        if (workspaceRoot != null && INSTANCES.remove(realPath(workspaceRoot)) instanceof AssetPlacement removed) {
            removed.stop();
        }
    }

    // resolves links so the same workspace reached through different paths still maps to one instance
    private static Path realPath(File file) {
        Path path = file.toPath().toAbsolutePath().normalize();
        try {
            return path.toRealPath();
        } catch (IOException e) {
            return path;
        }
    }

    private static String extensionOf(Path file) {
        String name = Objects.toString(file.getFileName(), "");
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    // Recognizes OS metadata files (Finder, Explorer, AppleDouble) so they do not prevent empty subfolders from being removed.
    private static boolean isOsJunk(Path file) {
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        return OS_JUNK.contains(name) || name.startsWith("._");
    }

    // on a name collision, uses name_1.ext, name_2.ext, ...; returns where the file ended up
    private static Path moveWithoutOverwrite(Path source, Path targetDir) throws IOException {
        Files.createDirectories(targetDir);
        String name = source.getFileName().toString();
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";

        for (int n = 0; n <= MAX_SUFFIX; n++) {
            try {
                return Files.move(source, targetDir.resolve(n == 0 ? name : base + '_' + n + ext));
            } catch (FileAlreadyExistsException taken) {
                // name taken, so try the next suffix (no REPLACE_EXISTING, we never overwrite anything)
            }
        }
        throw new FileAlreadyExistsException(source.toString(), null, "no free name found in " + targetDir);
    }

    // a real directory; symlinks and junctions don't count
    private static boolean isPlainDirectory(Path path) {
        try {
            BasicFileAttributes attrs = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            return attrs.isDirectory() && !attrs.isOther();
        } catch (IOException e) {
            return false;
        }
    }

    // collects failures: the first one is the main cause, the rest get attached as suppressed
    private static IOException merge(IOException current, IOException next) {
        if (current == null) return next;
        current.addSuppressed(next);
        return current;
    }

    private boolean start() {
        try {
            for (Rule rule : rules) Files.createDirectories(rule.dir());
            watch();
            executor.scheduleWithFixedDelay(this::ensureWatching, WATCHDOG_MS, WATCHDOG_MS, TimeUnit.MILLISECONDS);
            PhotonLog.info("AssetPlacement is watching: %s and %s", assetsRoot, fxpacksDir);
            return true;
        } catch (IOException | RuntimeException | LinkageError e) {
            PhotonLog.error("Failed to start AssetPlacement for: " + assetsRoot, e);
            stop(); // any startup failure undoes everything, so we don't leave an orphaned watcher behind
            return false;
        }
    }

    // (re)starts the watcher and schedules the initial/catch-up scan (delayed, since the watcher registers folders asynchronously)
    private void watch() {
        watchService.start(watchRoots, this::isIgnored, this::onWatchEvent);
        watchRoots.forEach(this::debounce);
    }

    // watchdog: if the watcher thread died, restart it and catch up on anything that may have been missed
    private void ensureWatching() {
        if (stopped || watchService.isRunning()) return;
        try {
            PhotonLog.warn("Photon watcher is not running; restarting.");
            watch();
            if (stopped) watchService.stop(); // stop() ran concurrently, so don't leave an orphaned watcher behind
        } catch (RuntimeException | LinkageError e) {
            PhotonLog.error("Failed to restart AssetPlacement watcher.", e); // don't rethrow: the FutureTask would cancel the watchdog
        }
    }

    private void stop() {
        stopped = true;
        watchService.stop(); // stop the event source first, then the consumer
        executor.shutdownNow();
        try {
            if (!executor.awaitTermination(STOP_AWAIT_MS, TimeUnit.MILLISECONDS)) {
                PhotonLog.warn("AssetPlacement worker did not terminate within the expected time.");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        pending.clear();
        PhotonLog.info("AssetPlacement watcher stopped.");
    }

    // watcher exclusion filter (cheap, no I/O); also used during scans
    private boolean isIgnored(Path path) {
        Path name = path.getFileName();
        return (name != null && name.toString().startsWith(".")) // .git, editor swap files, etc.
                || path.startsWith(shadersDir);
    }

    // rule for this file based on its extension; null if it's ignored or not a known asset
    private Rule ruleFor(Path file) {
        if (isIgnored(file)) return null;
        String ext = extensionOf(file);
        return rules.stream().filter(r -> r.exts().contains(ext)).findFirst().orElse(null);
    }

    // if path is inside a flat folder, returns the top-level subfolder that needs flattening;
    // null for files sitting directly in the flat folder or outside all of them
    private Path illegalFolderOf(Path path) {
        for (Path flat : flatDirs) {
            if (path.startsWith(flat) && !path.equals(flat)) {
                Path top = flat.resolve(flat.relativize(path).getName(0));
                return !top.equals(path) || isPlainDirectory(path) ? top : null;
            }
        }
        return null;
    }

    private void onWatchEvent(Path watchedDir, Path changed, ChangeKind kind) {
        if (stopped || kind == ChangeKind.DELETE) return; // we only move things, never delete
        // OVERFLOW: the watcher already resyncs the folder; scanning the root is a safety net (debounce collapses duplicates)
        if (kind == ChangeKind.OVERFLOW) watchRoots.stream().filter(changed::startsWith).forEach(this::debounce);
        else classify(changed);
    }

    // schedules the fix; returns whether the scan should go deeper into this path (not ignored, not an illegal folder)
    private boolean classify(Path path) {
        if (isIgnored(path)) return false;
        if (illegalFolderOf(path) instanceof Path illegal) {
            debounce(illegal);
            return false;
        }
        if (ruleFor(path) instanceof Rule rule && !rule.inPlace(path)) debounce(path);
        return true;
    }

    private void debounce(Path path) {
        schedule(path, DEBOUNCE_MS, 0, true);
    }

    private void schedule(Path path, long delayMs, int attempt, boolean replace) {
        if (stopped) return;
        try {
            pending.compute(path, (key, old) -> {
                if (old != null && !replace) return old;
                ScheduledFuture<?> next = executor.schedule(() -> run(key, attempt), delayMs, TimeUnit.MILLISECONDS);
                // cancel the old one only after the new one is scheduled: if schedule() fails, the old one stays
                if (old != null) old.cancel(false);
                return next;
            });
        } catch (RejectedExecutionException e) {
            if (!stopped) PhotonLog.warn("Could not schedule AssetPlacement task for '%s'.", path);
        }
    }

    // what to do depends on what the path is NOW: watched root -> scan; illegal folder -> flatten; otherwise -> move
    private void run(Path path, int attempt) {
        if (pending.remove(path) == null || stopped) return; // replaced by a newer scheduled task
        try {
            if (watchRoots.contains(path)) walk(path, this::classify);
            else if (illegalFolderOf(path) != null) flatten(path);
            else moveIfMisplaced(path);
        } catch (IOException e) {
            retry(path, attempt, e);
        } catch (RuntimeException | LinkageError e) { // FutureTask would swallow the Error silently
            PhotonLog.error("Unexpected error in AssetPlacement task for: " + path, e);
        }
    }

    // exponential backoff; only retries I/O failures (e.g. file still being written or locked by another process)
    private void retry(Path path, int attempt, IOException cause) {
        if (cause instanceof NoSuchFileException) return; // file vanished along the way, nothing to fix
        if (attempt + 1 >= MAX_ATTEMPTS) {
            PhotonLog.error("Giving up on '" + path + "' after " + MAX_ATTEMPTS + " attempts.", cause);
            return;
        }
        long delay = RETRY_BASE_MS << attempt; // 500, 1000, 2000, 4000, 8000
        PhotonLog.warn("Could not correct '%s' (%s). Retrying in %d ms (%d/%d).", path, cause, delay, attempt + 1, MAX_ATTEMPTS - 1);
        schedule(path, delay, attempt + 1, false);
    }

    // visit gets every entry; for directories, the return value says whether to go deeper (links are never followed)
    private void walk(Path start, Predicate<Path> visit) throws IOException {
        Files.walkFileTree(start, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                boolean descend = visit.test(dir);
                if (stopped) return FileVisitResult.TERMINATE;
                boolean junction = attrs.isOther() && !dir.equals(start); // never go into links
                return descend && !junction ? FileVisitResult.CONTINUE : FileVisitResult.SKIP_SUBTREE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                visit.test(file);
                return stopped ? FileVisitResult.TERMINATE : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException e) {
                if (!(e instanceof NoSuchFileException)) PhotonLog.warn("Skipping '%s' while walking: %s", file, e);
                return FileVisitResult.CONTINUE; // files vanishing mid-scan is normal in a live folder
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException e) {
                return FileVisitResult.CONTINUE;
            }
        });
    }

    // keeps a link inside the root from pointing the file outside of it
    private boolean isConfined(Path file) throws IOException {
        return file.toRealPath().startsWith((file.startsWith(fxpacksDir) ? fxpacksDir : assetsRoot).toRealPath());
    }

    // returns true if the file is a recognized asset (already in place or just moved)
    private boolean moveIfMisplaced(Path file) throws IOException {
        // NOFOLLOW_LINKS: symlinks are never moved, and we only touch what's really inside the watched roots
        if (!(ruleFor(file) instanceof Rule rule) || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || !isConfined(file)) {
            return false;
        }
        if (!rule.inPlace(file)) {
            PhotonLog.info("Corrected asset location: %s -> %s", file, moveWithoutOverwrite(file, rule.dir()));
        }
        return true;
    }

    // moves the subfolder's assets into the flat folder and removes the subfolder; if an unknown file is left over, the subfolder stays
    private void flatten(Path folder) throws IOException {
        if (stopped || !isPlainDirectory(folder)) return;
        PhotonLog.warn("Illegal subfolder inside a flat directory: %s. Moving its assets out and removing it.", folder);

        List<Path> entries = new ArrayList<>();
        walk(folder, entries::add);

        IOException failure = null;
        boolean kept = false;
        for (Path entry : entries.reversed()) { // children before parents
            try {
                // only removes empty folders or OS junk, never real content
                if (isPlainDirectory(entry) || isOsJunk(entry)) Files.delete(entry);
                else kept |= !moveIfMisplaced(entry);
            } catch (DirectoryNotEmptyException e) {
                // if nothing was kept, the folder really is empty and the OS just hasn't released it yet (e.g. Windows), so try again
                if (!kept) failure = merge(failure, e);
            } catch (NoSuchFileException ignored) {
                // already removed
            } catch (IOException e) {
                failure = merge(failure, e);
            }
        }

        if (failure != null) throw failure;
        if (kept) {
            PhotonLog.warn("Subfolder '%s' still contains files that are not recognised assets, so it was kept.", folder);
        } else {
            PhotonLog.info("Removed illegal subfolder: %s", folder);
        }
    }

    // dir: where files with these extensions go; nested: allows subfolders inside dir
    private record Rule(Path dir, boolean nested, Set<String> exts) {
        boolean inPlace(Path file) {
            return nested ? file.startsWith(dir) : dir.equals(file.getParent());
        }
    }
}
