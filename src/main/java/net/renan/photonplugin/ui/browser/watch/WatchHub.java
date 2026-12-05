package net.renan.photonplugin.ui.browser.watch;

import net.renan.photonplugin.io.PhotonLog;
import net.renan.photonplugin.io.PhotonWatchService;
import net.renan.photonplugin.ui.browser.fs.FileOps;

import java.io.File;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

final class WatchHub {

    private static final long RESTART_DEBOUNCE_MILLIS = 150L;
    private static final long RESYNC_DELAY_MILLIS = 400L;
    private static final long WATCHDOG_SECONDS = 15L;
    private static final long MAX_RETRY_SECONDS = 30L;
    private static final WatchHub INSTANCE = new WatchHub();

    private final PhotonWatchService service = new PhotonWatchService();
    private final List<Registration> registrations = new CopyOnWriteArrayList<>();
    private final ScheduledThreadPoolExecutor scheduler = newScheduler();
    private final Set<Registration> started = new HashSet<>();
    private ScheduledFuture<?> pendingRestart;
    private ScheduledFuture<?> pendingWatchdog;
    private int failedAttempts;

    private WatchHub() {
    }

    static WatchHub get() {
        return INSTANCE;
    }

    // Skips the plugin's own temp files and system junk, otherwise every operation we do would trigger a refresh.
    private static boolean isIgnored(Path path) {
        Path name = path.getFileName();
        if (name == null) return false;
        File file = new File(name.toString());
        return FileOps.isOwnTemporary(file) || FileOps.isSystemJunk(file);
    }

    private static ScheduledThreadPoolExecutor newScheduler() {
        ScheduledThreadPoolExecutor executor = new ScheduledThreadPoolExecutor(1,
                Thread.ofPlatform().name("Photon-WatchHub").daemon().factory());
        executor.setKeepAliveTime(30L, TimeUnit.SECONDS);
        executor.allowCoreThreadTimeOut(true);
        executor.setRemoveOnCancelPolicy(true);
        return executor;
    }

    Registration register(Path root, PhotonWatchService.ChangeListener listener) {
        Registration registration = new Registration(root.toAbsolutePath().normalize(), listener);
        registrations.add(registration);
        scheduleRestart(RESTART_DEBOUNCE_MILLIS);
        return registration;
    }

    void unregister(Registration registration) {
        if (registration != null && registrations.remove(registration) && registrations.isEmpty()) {
            scheduleRestart(RESTART_DEBOUNCE_MILLIS);
        }
    }

    private synchronized void scheduleRestart(long delayMillis) {
        if (pendingRestart != null) pendingRestart.cancel(false);
        pendingRestart = scheduler.schedule(this::restart, delayMillis, TimeUnit.MILLISECONDS);
    }

    private synchronized void armWatchdog() {
        if (pendingWatchdog != null) pendingWatchdog.cancel(false);
        pendingWatchdog = registrations.isEmpty() ? null
                : scheduler.schedule(this::watchdog, WATCHDOG_SECONDS, TimeUnit.SECONDS);
    }

    private void watchdog() {
        if (!registrations.isEmpty() && !service.isRunning()) {
            PhotonLog.warn("The shared directory watcher stopped unexpectedly; restarting it");
            restart();
            return;
        }
        armWatchdog();
    }

    private void restart() {
        List<Registration> current = List.copyOf(registrations);
        if (current.isEmpty()) {
            service.stop();
            started.clear();
            failedAttempts = 0;
            armWatchdog();
            return;
        }
        try {
            service.start(current.stream().map(Registration::root).distinct().toList(), WatchHub::isIgnored, this::dispatch);
        } catch (RuntimeException ex) {
            started.clear();
            failedAttempts++;
            long retrySeconds = Math.min(MAX_RETRY_SECONDS, 1L << Math.min(failedAttempts, 5));
            PhotonLog.error("Could not start the shared directory watcher (attempt %s); retrying in %ss", failedAttempts, retrySeconds, ex);
            scheduleRestart(TimeUnit.SECONDS.toMillis(retrySeconds));
            return;
        }
        failedAttempts = 0;
        List<Registration> resync = current.stream().filter(started::contains).toList();
        started.clear();
        started.addAll(current);
        if (!resync.isEmpty()) {
            scheduler.schedule(() -> resync.stream().filter(registrations::contains).forEach(registration ->
                            deliver(registration, registration.root(), registration.root(), PhotonWatchService.ChangeKind.OVERFLOW)),
                    RESYNC_DELAY_MILLIS, TimeUnit.MILLISECONDS);
        }
        armWatchdog();
    }

    private void dispatch(Path dir, Path changed, PhotonWatchService.ChangeKind kind) {
        for (Registration registration : registrations) {
            if (changed.startsWith(registration.root())) {
                deliver(registration, dir, changed, kind);
            }
        }
    }

    private void deliver(Registration registration, Path dir, Path changed, PhotonWatchService.ChangeKind kind) {
        try {
            registration.listener().onChange(dir, changed, kind);
        } catch (RuntimeException ex) {
            PhotonLog.error("A directory watcher listener failed for '%s'", registration.root(), ex);
        }
    }

    record Registration(Path root, PhotonWatchService.ChangeListener listener) {
    }
}