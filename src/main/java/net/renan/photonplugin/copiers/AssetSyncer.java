package net.renan.photonplugin.copiers;

import net.renan.photonplugin.copiers.CopyFilesToAssetsFolder.Mapping;
import net.renan.photonplugin.io.PhotonLog;
import net.renan.photonplugin.io.PhotonWatchService;
import net.renan.photonplugin.io.PhotonWatchService.ChangeKind;

import java.io.File;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;
import java.util.stream.Stream;

import static java.util.concurrent.TimeUnit.MILLISECONDS;
import static java.util.concurrent.TimeUnit.MINUTES;

// Runs one source -> target mapping: watches the source, batches up events (debounce), and hands them
// to the AssetMirror on a single worker thread.
final class AssetSyncer implements AutoCloseable {

    private static final long DEBOUNCE_MS = 300, WATCHDOG_MS = 30_000, CLOSE_WAIT_MS = 2_000;
    private static final long ARM_SETTLE_MS = 2_000, ARM_SETTLE_MAX_MS = 30_000;
    private static final long RETRY_MS = 2_000, RETRY_MAX_MS = 60_000;
    private static final int MAX_RETRIES = 6;
    // How often a full reconcile runs even though the watcher looks healthy (see watch()).
    private static final long SAFETY_SCAN_NS = MINUTES.toNanos(5);

    private final Path sourceRoot, targetRoot;
    private final Predicate<Path> excluded;
    private final AssetManifest manifest;
    private final AssetMirror mirror;
    private final PhotonWatchService watcher = new PhotonWatchService();
    private final ScheduledThreadPoolExecutor worker;
    private final Set<Path> pending = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean scheduled = new AtomicBoolean(), rootRecreated = new AtomicBoolean();
    private volatile boolean closed;
    // Only touched by the worker thread (and by close() once the worker has finished).
    private boolean armChecked, periodicScan;
    private long lastFullScan = System.nanoTime();
    private int retries;
    private ScheduledFuture<?> retryTask;

    AssetSyncer(File workspaceRoot, Mapping mapping) {
        var root = workspaceRoot.toPath().toAbsolutePath().normalize();
        this.excluded = mapping::excludes;
        this.sourceRoot = root.resolve(mapping.source()).normalize();
        this.targetRoot = root.resolve(mapping.target()).normalize();
        this.manifest = new AssetManifest(root, mapping, targetRoot);
        this.mirror = new AssetMirror(sourceRoot, targetRoot, excluded, manifest, () -> closed);
        this.worker = new ScheduledThreadPoolExecutor(1,
                Thread.ofPlatform().daemon().name("Photon-Sync " + mapping.source()).factory(),
                new ThreadPoolExecutor.DiscardPolicy());
        worker.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
        worker.setRemoveOnCancelPolicy(true); // a cancelled retry leaves the queue right away instead of lingering for up to 60 s
    }

    private static boolean hasAncestorIn(Set<Path> paths, Path path) {
        return Stream.iterate(path.getParent(), Objects::nonNull, Path::getParent).anyMatch(paths::contains);
    }

    void start() {
        PhotonLog.info("Syncing '%s' -> '%s'.", sourceRoot, targetRoot);
        worker.execute(guarded(manifest::load)); // first in the queue, so no event (or drain) can run before the manifest is loaded
        worker.scheduleWithFixedDelay(guarded(this::watch), 0, WATCHDOG_MS, MILLISECONDS); // the first run is the startup, the rest are the watchdog
    }

    @Override
    public void close() {
        closed = true;
        watcher.stop();
        worker.shutdown();
        // Once this returns nothing is in flight, so nothing writes to the target, manifest or log afterwards
        // (and nothing races with a start() that comes right after).
        boolean finished = false;
        try {
            finished = worker.awaitTermination(CLOSE_WAIT_MS, MILLISECONDS);
            if (!finished)
                PhotonLog.warn("Asset sync worker of '%s' is finishing a long operation; it stops right after it.", sourceRoot);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        watcher.stop(); // safe to call twice; covers a watch() still running that may have restarted the watcher
        // reconcile() skips its save once closed, so what was copied right before this would otherwise be forgotten
        // (and never removed if it later left the source). Only safe once the worker is done with the manifest.
        if (finished) manifest.save();
    }

    // Runs at startup and then every WATCHDOG_MS. The watcher can die silently if its loop crashes, and it may not even
    // start (e.g. inotify limit). A fresh watcher means a full reconcile, since events from the gap were lost.
    // Without a watcher, the periodic scan keeps the mirror up to date.
    // A running watcher can still miss things (a folder that failed to register is only logged, and a file we gave up on
    // isn't retried until it changes), so every SAFETY_SCAN_NS we reconcile from the root anyway.
    private void watch() {
        if (watcher.isRunning()) {
            if (System.nanoTime() - lastFullScan >= SAFETY_SCAN_NS) {
                periodicScan = true;
                request(sourceRoot, 0);
            }
            return;
        }
        try {
            watcher.start(List.of(sourceRoot), excluded, this::onChange);
            if (closed) watcher.stop(); // a concurrent close() may have done its final stop() before this start()
            armChecked = false; // the new watcher arms asynchronously, so re-enable the safety rescan
            PhotonLog.info("Watching '%s' for changes.", sourceRoot);
        } catch (RuntimeException e) {
            PhotonLog.warn("File watcher of '%s' is unavailable (%s); syncing by periodic scan, retrying in %d s.",
                    sourceRoot, Objects.requireNonNullElse(e.getCause(), e).getMessage(), WATCHDOG_MS / 1000);
        }
        request(sourceRoot, 0);
    }

    private void onChange(Path watchedDir, Path changed, ChangeKind kind) {
        if (kind == ChangeKind.CREATE && changed.equals(sourceRoot)) rootRecreated.set(true);
        // Lost events (overflow) or a recreated root: the only safe move is reconciling from the root.
        var path = kind == ChangeKind.OVERFLOW || sourceRoot.startsWith(changed) ? sourceRoot : changed;
        request(path, DEBOUNCE_MS);
    }

    // Queues the path and schedules a single drain. Requests already covered by a pending ancestor are ignored.
    private void request(Path path, long delayMs) {
        if (!path.startsWith(sourceRoot) || hasAncestorIn(pending, path)) return;
        pending.add(path);
        if (!closed && scheduled.compareAndSet(false, true))
            worker.schedule(guarded(this::drain), delayMs, MILLISECONDS);
    }

    private ScheduledFuture<?> rescanIn(long delayMs) {
        return worker.schedule(guarded(() -> request(sourceRoot, 0)), delayMs, MILLISECONDS);
    }

    // Keeps an exception from killing the worker thread (which would silently stop the sync) and skips anything left after close().
    private Runnable guarded(Runnable body) {
        return () -> {
            if (closed) return;
            try {
                body.run();
            } catch (RuntimeException | Error e) {
                PhotonLog.error("Unexpected error in the asset sync worker.", e);
            }
        };
    }

    private void drain() {
        scheduled.set(false); // reset before taking the batch, so an event arriving mid-reconcile schedules a new drain
        mirror.releaseIfSourceLost(rootRecreated.getAndSet(false));
        var batch = takePending();
        if (batch.isEmpty()) return;
        long started = System.nanoTime();
        boolean clean = mirror.reconcile(batch);
        long elapsedMs = (System.nanoTime() - started) / 1_000_000;
        if (batch.contains(sourceRoot)) lastFullScan = System.nanoTime();
        // A routine safety scan that found everything in sync isn't worth a log line every few minutes.
        boolean routine = periodicScan && clean && mirror.changes() == 0;
        periodicScan = false;
        if (!routine) PhotonLog.info("Reconciled %d path(s) in %d ms.", batch.size(), elapsedMs);
        if (!armChecked) { // the watcher arms asynchronously, so a second pass catches anything that slipped through that window
            armChecked = true;
            rescanIn(Math.clamp(4 * elapsedMs, ARM_SETTLE_MS, ARM_SETTLE_MAX_MS));
        }
        retryIfFailed(clean);
    }

    private Set<Path> takePending() {
        var batch = new HashSet<Path>();
        for (var path : pending) if (pending.remove(path)) batch.add(path);
        batch.removeIf(path -> hasAncestorIn(batch, path)); // reconciling a folder already covers everything inside it
        return batch;
    }

    // For temporary failures (locked file, etc.): retry with exponential backoff, up to MAX_RETRIES times.
    private void retryIfFailed(boolean clean) {
        if (clean) retries = 0;
        else if (++retries <= MAX_RETRIES) {
            if (retryTask != null) retryTask.cancel(false);
            retryTask = rescanIn(Math.min(RETRY_MS << (retries - 1), RETRY_MAX_MS));
        } else {
            PhotonLog.warn("Giving up after %d retries; pending failures will be retried on the next change.", MAX_RETRIES);
            retries = 0;
        }
    }
}