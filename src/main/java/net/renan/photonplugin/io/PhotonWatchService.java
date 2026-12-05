package net.renan.photonplugin.io;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import java.util.stream.Stream;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardWatchEventKinds.*;

public final class PhotonWatchService implements AutoCloseable {

    private static final Duration STOP_JOIN_TIMEOUT = Duration.ofSeconds(2);
    // Guards against cyclic junctions/mounts that would make the scan run forever
    private static final int MAX_DEPTH = 64;

    private static final Map<WatchEvent.Kind<?>, ChangeKind> KINDS = Map.of(
            ENTRY_CREATE, ChangeKind.CREATE, ENTRY_MODIFY, ChangeKind.MODIFY,
            ENTRY_DELETE, ChangeKind.DELETE, OVERFLOW, ChangeKind.OVERFLOW);

    // Swapped atomically so start() and stop() can be called from different threads
    private final AtomicReference<Session> session = new AtomicReference<>();

    // Wraps the user's filter: if it throws, the path is treated as excluded.
    // The error is only logged once to avoid spamming the log.
    private static Predicate<Path> failSafe(Predicate<Path> filter) {
        var reported = new AtomicBoolean();
        return path -> {
            try {
                return filter.test(path);
            } catch (RuntimeException e) {
                if (reported.compareAndSet(false, true))
                    PhotonLog.error("Exclusion filter threw exception for '" + path + "'; excluding.", e);
                return true;
            }
        };
    }

    // True if root is already covered by the recursive watch on outer. A symlink or an excluded
    // path between the two breaks that, because outer's watch wouldn't actually reach root.
    private static boolean isNestedIn(Path root, Path outer, Predicate<Path> exclusion) {
        return !root.equals(outer) && root.startsWith(outer)
                && Stream.iterate(root, p -> p != null && p.startsWith(outer), Path::getParent)
                .noneMatch(p -> Files.isSymbolicLink(p) || exclusion.test(p));
    }

    // Starts watching, replacing any previous session. Duplicate roots and roots already covered
    // by another root get dropped, since every root is watched recursively anyway.
    public void start(List<Path> rootsToWatch, Predicate<Path> exclusionFilter, ChangeListener listener) {
        Objects.requireNonNull(listener, "listener");
        stop();
        Predicate<Path> filter = failSafe(Objects.requireNonNullElse(exclusionFilter, p -> false));

        List<Path> distinctRoots = Stream.ofNullable(rootsToWatch).flatMap(List::stream)
                .filter(Objects::nonNull)
                .map(root -> root.toAbsolutePath().normalize())
                .distinct()
                .toList();
        List<Path> roots = distinctRoots.stream()
                .filter(root -> distinctRoots.stream().noneMatch(outer -> isNestedIn(root, outer, filter)))
                .toList();
        if (roots.isEmpty()) return;

        var fresh = new Session(roots, filter, listener);
        // If a concurrent start() got in first, shut down the session we just replaced
        if (session.getAndSet(fresh) instanceof Session raced) raced.shutdown();
        try {
            fresh.thread.start();
        } catch (RuntimeException | Error e) {
            // The thread never started, so don't leave a dead session published
            session.compareAndSet(fresh, null);
            fresh.shutdown();
            throw e;
        }
    }

    public void stop() {
        if (session.getAndSet(null) instanceof Session current) current.shutdown();
    }

    @Override
    public void close() {
        stop();
    }

    public boolean isRunning() {
        return session.get() instanceof Session current && current.running;
    }

    public enum ChangeKind {CREATE, MODIFY, DELETE, OVERFLOW}

    // Runs on the watcher thread, so it has to return quickly: a slow listener delays every event and
    // can overflow the OS queue. watchedDir is the registered directory and changedPath the entry that
    // changed. On OVERFLOW both are that directory: events were lost, and its current entries follow as CREATE.
    @FunctionalInterface
    public interface ChangeListener {
        void onChange(Path watchedDir, Path changedPath, ChangeKind kind);
    }

    // One run of the watcher: owns the NIO WatchService and the thread that consumes its events.
    // keyToDir and activeRoots are only touched by that thread, so they don't need any locking.
    private static final class Session implements Runnable {

        private final WatchService nio;
        private final List<Path> roots;
        private final Predicate<Path> exclusion;
        private final ChangeListener listener;
        private final Thread thread = Thread.ofPlatform().name("Photon-WatchService").daemon().unstarted(this);
        // NIO only registers one directory at a time, so every subdirectory needs its own key
        private final Map<WatchKey, Path> keyToDir = new HashMap<>();
        // Roots that exist and are actually being watched (the rest are waiting to be created)
        private final Set<Path> activeRoots = new HashSet<>();
        private volatile boolean running = true;

        Session(List<Path> roots, Predicate<Path> exclusion, ChangeListener listener) {
            try {
                this.nio = FileSystems.getDefault().newWatchService();
            } catch (IOException e) {
                throw new UncheckedIOException("[Photon] [WatchService] Failed to initialize WatchService", e);
            }
            this.roots = roots;
            this.exclusion = exclusion;
            this.listener = listener;
        }

        // Walks up the path until it finds a directory that actually exists
        private static Path nearestDirectory(Path path) {
            return Stream.iterate(path, Objects::nonNull, Path::getParent)
                    .filter(Files::isDirectory).findFirst().orElse(null);
        }

        // A directory disappearing mid-scan is a normal race, not something worth a warning
        private static boolean isVanished(Exception e) {
            Throwable t = e instanceof DirectoryIteratorException die ? die.getCause() : e;
            return t instanceof NoSuchFileException || t instanceof NotDirectoryException;
        }

        // Stops the session and waits (with a timeout) for the thread to finish, unless called from that thread
        void shutdown() {
            halt();
            if (thread == Thread.currentThread() || !thread.isAlive()) return;
            try {
                if (!thread.join(STOP_JOIN_TIMEOUT))
                    PhotonLog.warn("Photon-WatchService thread did not terminate within the expected time.");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        // Closing the WatchService makes nio.take() throw ClosedWatchServiceException, which unblocks the loop
        private void halt() {
            running = false;
            try {
                nio.close();
            } catch (IOException e) {
                PhotonLog.warn("Error while closing WatchService: %s", e.getMessage());
            }
        }

        @Override
        public void run() {
            try {
                for (Path root : roots) {
                    if (!running) return;
                    if (!Files.isDirectory(root))
                        PhotonLog.warn("Watch root '%s' does not exist yet. Watching nearest existing ancestor '%s' (non-recursively) until created.", root, nearestDirectory(root));
                    // report=false: files that already exist at startup aren't sent as CREATE
                    arm(root, false);
                }
                eventLoop();
            } catch (ClosedWatchServiceException | InterruptedException ignored) {
                // Normal shutdown via stop()
            } catch (RuntimeException | Error e) {
                PhotonLog.error("Unexpected error in Photon WatchService loop; the watcher has stopped.", e);
            } finally {
                halt();
            }
        }

        private void eventLoop() throws InterruptedException {
            while (running) {
                var key = nio.take();
                Path dir = keyToDir.get(key);
                var events = key.pollEvents();

                if (dir != null) {
                    for (var event : events) {
                        if (!running) return;
                        try {
                            handle(dir, event);
                        } catch (RuntimeException e) {
                            // One bad event shouldn't take the whole watcher down
                            if (running)
                                PhotonLog.error("Error while handling events for '" + dir + "'; the watcher keeps running.", e);
                        }
                    }
                }

                if (!running) return;
                // Drop keys we don't need anymore (e.g. an ancestor whose root now exists).
                // If reset() fails the directory is gone, so its root goes back to pending.
                if (dir != null && !isNeeded(dir)) {
                    key.cancel();
                    keyToDir.remove(key);
                } else if (!key.reset() && keyToDir.remove(key) instanceof Path gone) {
                    activeRoots.remove(gone);
                    armPending(gone);
                }
            }
        }

        // Turns a raw NIO event into a listener call. If dir is just an ancestor of a root that
        // doesn't exist yet (not covered), we only look for the root to show up and don't notify.
        private void handle(Path dir, WatchEvent<?> event) {
            ChangeKind kind = KINDS.get(event.kind());
            boolean covered = isUnderActiveRoot(dir);
            if (kind == ChangeKind.OVERFLOW) {
                if (covered) {
                    resync(dir);
                } else {
                    PhotonLog.warn("File system event queue overflowed under '%s'; re-checking.", dir);
                    armPending(dir);
                }
            } else if (kind != null && event.context() instanceof Path name) {
                Path changed = dir.resolve(name);
                if (!covered) {
                    if (kind == ChangeKind.CREATE) armPending(changed);
                } else if (!exclusion.test(changed)) {
                    // NOFOLLOW_LINKS so symlinks to directories count as plain files and can't cause cycles
                    boolean isDir = kind != ChangeKind.DELETE && Files.isDirectory(changed, NOFOLLOW_LINKS);
                    // A new directory isn't reported directly. We scan it so its subdirectories get
                    // registered and anything created inside before that point is still reported.
                    if (!isDir) notifyListener(dir, changed, kind);
                    else if (kind == ChangeKind.CREATE) scan(changed, true);
                }
            }
        }

        // After an OVERFLOW some events were lost, so tell the listener and re-send everything in
        // the directory as CREATE. That lets it rebuild its state from scratch.
        private void resync(Path dir) {
            PhotonLog.warn("Event queue overflow for '%s'; reconciling.", dir);
            notifyListener(dir, dir, ChangeKind.OVERFLOW);
            if (!running) return;
            try (var entries = Files.newDirectoryStream(dir, p -> !exclusion.test(p))) {
                for (Path entry : entries) {
                    if (!running) return;
                    try {
                        if (!Files.isDirectory(entry, NOFOLLOW_LINKS)) notifyListener(dir, entry, ChangeKind.CREATE);
                        else if (register(entry) == Registration.NEW) scan(entry, true);
                    } catch (IOException e) {
                        if (running && !isVanished(e)) PhotonLog.warn("Failed to resync '%s': %s", entry, e);
                    }
                }
            } catch (IOException | DirectoryIteratorException e) {
                if (running && !isVanished(e)) PhotonLog.warn("Failed to resync '%s': %s", dir, e);
            }
        }

        // Starts watching a root. If it doesn't exist yet, we register the closest existing ancestor
        // and work our way down as the missing directories get created.
        // report=true sends what we find as CREATE (used when the root shows up later).
        private void arm(Path root, boolean report) {
            try {
                Path anchor = nearestDirectory(root);
                while (anchor != null) {
                    if (anchor.equals(root)) {
                        activeRoots.add(root);
                        if (!exclusion.test(root)) scan(root, report);
                        return;
                    }
                    register(anchor);
                    // Check again: a closer directory may have been created while we were registering
                    Path closer = nearestDirectory(root);
                    if (anchor.equals(closer)) return;
                    anchor = closer;
                }
                PhotonLog.warn("Cannot watch '%s': no existing ancestor directory found.", root);
            } catch (IOException | RuntimeException e) {
                if (running) PhotonLog.warn("Failed to register watch root '%s': %s", root, e);
            }
        }

        // Tries to activate any pending roots below a path that just appeared
        private void armPending(Path under) {
            roots.stream().filter(root -> root.startsWith(under) && !activeRoots.contains(root))
                    .forEach(root -> arm(root, true));
        }

        // Walks the tree with a stack (no recursion) and registers every subdirectory, since NIO
        // doesn't watch recursively. With report=true it also notifies about what it finds.
        private void scan(Path start, boolean report) {
            Deque<Path> pending = new ArrayDeque<>(List.of(start));
            int failures = 0;
            while (running && !pending.isEmpty()) {
                Path dir = pending.pop();
                if (dir.getNameCount() - start.getNameCount() > MAX_DEPTH) {
                    PhotonLog.warn("Not descending into '%s': more than %d levels deep (cyclic junction or mount?).", dir, MAX_DEPTH);
                    continue;
                }
                try {
                    // ALIAS means this same physical directory was already registered under another path
                    if (register(dir) == Registration.ALIAS) continue;
                    if (report)
                        notifyListener(Objects.requireNonNullElse(dir.getParent(), dir), dir, ChangeKind.CREATE);
                    try (var entries = Files.newDirectoryStream(dir, p -> !exclusion.test(p))) {
                        for (Path entry : entries) {
                            if (Files.isDirectory(entry, NOFOLLOW_LINKS)) pending.push(entry);
                            else if (report) notifyListener(dir, entry, ChangeKind.CREATE);
                        }
                    }
                } catch (IOException | DirectoryIteratorException e) {
                    // Only the first failure is logged in detail; the rest get summed up at the end
                    if (!isVanished(e) && failures++ == 0) PhotonLog.warn("Failed to watch '%s': %s", dir, e);
                }
            }
            if (failures > 1) PhotonLog.warn("%d directories under '%s' could not be watched.", failures, start);
        }

        // Registering the same directory twice returns the same WatchKey, which is how we spot
        // different paths that point to the same physical directory (ALIAS).
        private Registration register(Path dir) throws IOException {
            WatchKey key = dir.register(nio, ENTRY_CREATE, ENTRY_MODIFY, ENTRY_DELETE);
            Path known = keyToDir.get(key);
            if (dir.equals(known)) return Registration.KNOWN;
            try {
                if (known != null && Files.isSameFile(known, dir)) return Registration.ALIAS;
            } catch (IOException ignored) {
                // Couldn't compare them (e.g. the directory vanished), so treat it as a new registration
            }
            keyToDir.put(key, dir);
            return Registration.NEW;
        }

        private boolean isUnderActiveRoot(Path dir) {
            return activeRoots.stream().anyMatch(dir::startsWith);
        }

        // A registered directory is only needed if it's inside an active root, or if it's an
        // ancestor of a root that doesn't exist yet
        private boolean isNeeded(Path dir) {
            return isUnderActiveRoot(dir) || roots.stream().anyMatch(r -> r.startsWith(dir) && !activeRoots.contains(r));
        }

        // Keeps the watcher safe from listener failures. The Thread.interrupted() in finally clears
        // any interrupt the listener left behind, which would otherwise break nio.take() in the loop.
        private void notifyListener(Path watchedDir, Path changedPath, ChangeKind kind) {
            if (!running) return;
            try {
                listener.onChange(watchedDir, changedPath, kind);
            } catch (RuntimeException | LinkageError | AssertionError e) {
                PhotonLog.error("Listener error for " + kind + " on '" + changedPath + "'", e);
            } finally {
                Thread.interrupted();
            }
        }

        private enum Registration {NEW, KNOWN, ALIAS}
    }
}