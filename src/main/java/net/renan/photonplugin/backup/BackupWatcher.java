package net.renan.photonplugin.backup;

import net.renan.photonplugin.io.PhotonLog;
import net.renan.photonplugin.io.PhotonWatchService;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

final class BackupWatcher implements AutoCloseable {
    // Debounce: waits for 3s with no new changes before backing up, but never delays more than 30s past the first change.
    private static final long DEBOUNCE_NANOS = TimeUnit.SECONDS.toNanos(3);
    private static final long MAX_WAIT_NANOS = TimeUnit.SECONDS.toNanos(30);
    // Every 30s, checks that the watch service is still alive and restarts it if it died.
    private static final long WATCHDOG_SECONDS = 30;
    // Retries back off exponentially (5s, 10s, 20s...) up to 1 min; after 5 retries (the 6th failure in a row), it gives up and waits for the next file change.
    private static final long RETRY_BASE_MILLIS = TimeUnit.SECONDS.toMillis(5);
    private static final long RETRY_MAX_MILLIS = TimeUnit.MINUTES.toMillis(1);
    private static final int MAX_RETRIES = 5;
    private final ScheduledThreadPoolExecutor executor;
    private final Path backupsRoot;
    private final Runnable bindLog;
    private final Job onBackup;
    private final PhotonWatchService watchService = new PhotonWatchService();
    private final PhotonWatchService.ChangeListener listener;
    private final ThreadLocal<Boolean> logBound = new ThreadLocal<>();
    private final AtomicBoolean pending = new AtomicBoolean();
    private volatile boolean active;
    private volatile long firstChange;
    private volatile long lastChange;
    private volatile ScheduledFuture<?> timer;
    private volatile ScheduledFuture<?> watchdog;
    private volatile List<Path> watchedRoots = List.of();
    private volatile List<Path> excludedRoots;
    private int failures;
    private boolean idleLogged;

    BackupWatcher(File backupsRootFolder, Runnable bindLog, Job onBackup) {
        this.backupsRoot = backupsRootFolder.toPath().toAbsolutePath().normalize();
        this.excludedRoots = List.of(backupsRoot);
        this.bindLog = bindLog;
        this.onBackup = onBackup;
        this.executor = newExecutor(backupsRoot);
        this.listener = (watchedRoot, changedPath, kind) -> {
            bindLogOnce();
            if (kind == PhotonWatchService.ChangeKind.OVERFLOW) {
                PhotonLog.warn("Photon backup watcher lost events under '%s'; scheduling a backup to reconcile.", watchedRoot);
            }
            onChange();
        };
    }

    private static ScheduledThreadPoolExecutor newExecutor(Path backupsRoot) {
        String workspace = Optional.ofNullable(backupsRoot.getParent()).map(Path::getParent)
                .map(Path::getFileName).map(Path::toString).orElse("?");
        ScheduledThreadPoolExecutor executor = new ScheduledThreadPoolExecutor(1,
                Thread.ofPlatform().daemon().name("Photon-Backup-" + workspace).factory(),
                new ThreadPoolExecutor.DiscardPolicy());
        executor.setRemoveOnCancelPolicy(true);
        executor.setKeepAliveTime(30, TimeUnit.SECONDS);
        executor.allowCoreThreadTimeOut(true);
        executor.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
        return executor;
    }

    private static Path realOrNull(Path path) {
        try {
            return path.toRealPath();
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private void bindLogOnce() {
        if (logBound.get() == null) {
            bindLog.run();
            logBound.set(Boolean.TRUE);
        }
    }

    private Runnable guarded(Runnable task) {
        return () -> {
            try {
                bindLog.run();
                task.run();
            } catch (RuntimeException | LinkageError | AssertionError e) {
                // Don't let the exception escape: with scheduleWithFixedDelay that would cancel the watchdog.
                PhotonLog.error("Photon backup task failed.", e);
            }
        };
    }

    void runAsync(Runnable task) {
        executor.execute(guarded(task));
    }

    private void retryLater(long delayMillis) {
        if (active) executor.schedule(guarded(this::onChange), delayMillis, TimeUnit.MILLISECONDS);
    }

    synchronized void start(List<Path> roots) {
        if (executor.isShutdown()) return;
        if (roots.isEmpty()) {
            stop();
            return;
        }
        // Same folders and already watching: don't restart (applySettings calls start every time settings are reapplied).
        if (roots.equals(watchedRoots) && watchService.isRunning()) return;

        stop();
        pending.set(false);
        idleLogged = false;
        watchedRoots = List.copyOf(roots);
        active = true;
        watchdog = executor.scheduleWithFixedDelay(guarded(this::arm), WATCHDOG_SECONDS, WATCHDOG_SECONDS, TimeUnit.SECONDS);
        arm();
    }

    private synchronized void arm() {
        if (!active) return;
        // Cheap (a few syscalls every 30s), and it picks up a backups folder that was created or swapped after start.
        refreshExclusions();
        if (watchService.isRunning()) return;
        try {
            watchService.start(watchedRoots, this::isExcluded, listener);
            if (!watchService.isRunning()) {
                // The session may already have ended (e.g. its thread died or the watch service couldn't be created).
                // Don't trigger a backup here, or the watchdog would produce a spurious one every 30s.
                if (!idleLogged) {
                    idleLogged = true;
                    PhotonLog.warn("Photon backup watch service is not running (nothing to watch or watcher stopped); will retry: %s", watchedRoots);
                }
                return;
            }
            idleLogged = false;
            PhotonLog.info("Photon backup watch service started for: %s", watchedRoots);
            // Covers any events missed while the watcher was stopped.
            onChange();
        } catch (RuntimeException | Error e) {
            PhotonLog.error("Could not start the Photon backup watch service; will retry.", e);
        }
    }

    synchronized void stop() {
        active = false;
        pending.set(false);
        Stream.of(timer, watchdog).filter(Objects::nonNull).forEach(scheduled -> scheduled.cancel(false));
        watchService.stop();
    }

    @Override
    public synchronized void close() {
        stop();
        executor.shutdown();
    }

    boolean isRunning() {
        return watchService.isRunning();
    }

    // Folders the watcher ignores: the backups folder as configured, its real path, and the way each watched root sees it
    // (through a symlink). Keeps the backups we write from being treated as changes.
    private void refreshExclusions() {
        Set<Path> result = new LinkedHashSet<>();
        result.add(backupsRoot);

        Path real = realOrNull(backupsRoot);
        if (real != null) {
            result.add(real);
            for (Path root : watchedRoots) {
                Path realRoot = realOrNull(root);
                if (realRoot != null && real.startsWith(realRoot)) {
                    // Same folder, written the way the watched root sees it (e.g. through a symlink).
                    result.add(root.resolve(realRoot.relativize(real)).normalize());
                }
            }
        }
        excludedRoots = List.copyOf(result);
    }

    private boolean isExcluded(Path path) {
        return excludedRoots.stream().anyMatch(path::startsWith);
    }

    // In a burst of events only the first one schedules the timer (pending); the rest just update lastChange.
    private void onChange() {
        if (!active) return;
        long now = System.nanoTime();
        lastChange = now;
        if (pending.compareAndSet(false, true)) {
            firstChange = now;
            schedule(DEBOUNCE_NANOS);
        }
    }

    private void schedule(long delayNanos) {
        timer = executor.schedule(guarded(this::fire), delayNanos, TimeUnit.NANOSECONDS);
    }

    private void fire() {
        if (!pending.get()) return;
        if (!active) {
            // stop() ran between onChange and this timer: clear the flag so the next start() doesn't get stuck.
            // The monitor keeps us from wiping a legitimate pending set by a concurrent start().
            synchronized (this) {
                if (!active) {
                    pending.set(false);
                    return;
                }
            }
        }
        long now = System.nanoTime();
        // Waits whichever is shorter: the time left until 3s of quiet, or until the 30s cap since the first change.
        long wait = Math.min(DEBOUNCE_NANOS - (now - lastChange), MAX_WAIT_NANOS - (now - firstChange));
        if (wait > 0) {
            schedule(wait);
            return;
        }
        if (pending.compareAndSet(true, false)) runBackup();
    }

    private void runBackup() {
        try {
            onBackup.run();
            failures = 0;
        } catch (Exception | LinkageError | AssertionError e) {
            // pending was already reset: without rescheduling, the change would be lost until the next event.
            if (failures >= MAX_RETRIES) {
                failures = 0;
                PhotonLog.error("Photon backup failed after " + MAX_RETRIES + " retries; waiting for the next file change.", e);
                return;
            }
            long delay = Math.min(RETRY_MAX_MILLIS, RETRY_BASE_MILLIS << failures++);
            switch (e) {
                case BackupOperations.IncompleteBackupException incomplete ->
                        PhotonLog.warn("Photon backup is incomplete (%s); retrying in %ds.", incomplete.getMessage(), delay / 1000);
                default -> PhotonLog.error("Photon backup failed; retrying in " + delay / 1000 + "s.", e);
            }
            retryLater(delay);
        }
    }

    @FunctionalInterface
    interface Job {
        void run() throws Exception;
    }
}