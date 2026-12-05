package net.renan.photonplugin.ui.browser.watch;

import net.renan.photonplugin.io.PhotonLog;
import net.renan.photonplugin.io.PhotonWatchService;
import net.renan.photonplugin.ui.browser.BrowserPanel;
import net.renan.photonplugin.ui.browser.fs.FileOps;
import net.renan.photonplugin.ui.browser.naming.FileNameParts;
import net.renan.photonplugin.ui.browser.naming.FileNameRules;
import net.renan.photonplugin.ui.browser.naming.StrictNameEnforcer;

import javax.swing.*;
import java.awt.event.HierarchyEvent;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

// Keeps a browser panel in sync with its folder on disk. It watches the folder (through the shared WatchHub) while the
// panel is displayable and refreshes the browser after changes. For the strict-naming extensions it also fixes the names
// of the files and folders that show up, and when it starts it recovers the temporary files an interrupted operation
// left behind.
public final class DirectoryWatcher {

    // Changes are given time to settle, so a burst of events causes a single refresh
    private static final int REFRESH_DEBOUNCE_MILLIS = 200;
    // How long to wait before trying again when the browser is suppressing watcher refreshes because of its own
    // operations
    private static final int REFRESH_RETRY_WHILE_SUPPRESSED_MILLIS = 250;
    // A new file may still be written by another program, so before renaming it the watcher waits for it to be writable,
    // for about 3 seconds at most
    private static final int UNLOCK_ATTEMPTS = 12;
    private static final long UNLOCK_DELAY_MILLIS = 250L;
    // The startup scans of all the watchers run one at a time
    private static final Object STARTUP_SCAN_LOCK = new Object();

    private DirectoryWatcher() {
    }

    public static void attachDirectoryWatcher(JPanel panel, BrowserPanel browser, Supplier<File> targetDirGetter,
                                              PhotonWatchService.ChangeListener extraListener) {
        File dir = targetDirGetter.get();
        if (dir == null) return;
        if (!dir.exists() && !dir.mkdirs()) {
            PhotonLog.warn("Could not create watched directory: " + dir.getAbsolutePath());
        }

        Controller controller = new Controller(panel, browser, dir, extraListener);
        panel.addHierarchyListener(e -> {
            long flags = e.getChangeFlags();
            if ((flags & HierarchyEvent.DISPLAYABILITY_CHANGED) != 0) {
                if (panel.isDisplayable()) {
                    controller.activate();
                } else {
                    controller.deactivate();
                }
            }
            if ((flags & HierarchyEvent.SHOWING_CHANGED) != 0 && panel.isShowing()) {
                controller.onShown();
            }
        });
        if (panel.isDisplayable()) {
            controller.activate();
        }
    }

    // A single daemon thread that exits after 30 seconds without work. Tasks run in the order they were submitted
    private static ThreadPoolExecutor newSerialExecutor(String threadName) {
        ThreadPoolExecutor executor = new ThreadPoolExecutor(1, 1, 30L, TimeUnit.SECONDS, new LinkedBlockingQueue<>(),
                Thread.ofPlatform().name(threadName).daemon().factory());
        executor.allowCoreThreadTimeOut(true);
        return executor;
    }

    // One watching session of a controller: its own event thread, the startup task, and a flag that makes callbacks
    // still in flight from an older session do nothing
    private static final class Activation {
        final ThreadPoolExecutor events = newSerialExecutor("Photon-DirectoryWatcher-events");
        volatile boolean live = true;
        Future<?> startup;
    }

    private static final class Controller {

        private final JPanel panel;
        private final BrowserPanel browser;
        private final File dir;
        private final PhotonWatchService.ChangeListener extraListener;
        private final boolean strictNaming;
        private final Timer refreshTimer;
        private final AtomicBoolean refreshPosted = new AtomicBoolean();
        private volatile boolean active = false;
        private Activation current;
        private WatchHub.Registration registration;
        private boolean refreshDeferred;

        Controller(JPanel panel, BrowserPanel browser, File dir, PhotonWatchService.ChangeListener extraListener) {
            this.panel = panel;
            this.browser = browser;
            this.dir = dir;
            this.extraListener = extraListener;
            this.strictNaming = FileNameRules.requiresStrictNaming(browser.getExtension());
            this.refreshTimer = new Timer(REFRESH_DEBOUNCE_MILLIS, e -> flushRefresh());
            this.refreshTimer.setRepeats(false);
        }

        // The startup validation is queued before the watch is registered, on the same single thread as the change
        // events, so the events are only handled after it finishes
        synchronized void activate() {
            if (active) return;
            active = true;
            Activation activation = new Activation();
            current = activation;
            activation.startup = activation.events.submit(() -> validateStartup(activation));
            try {
                registration = WatchHub.get().register(dir.toPath(),
                        (root, changed, kind) -> enqueue(activation, root, changed, kind));
            } catch (RuntimeException ex) {
                PhotonLog.error("Could not start the directory watcher for '%s'", dir.getAbsolutePath(), ex);
            }
        }

        // The live flag makes callbacks from an old activation that are still in flight do nothing.
        synchronized void deactivate() {
            if (!active) return;
            active = false;
            Activation activation = current;
            current = null;
            if (activation != null) {
                activation.live = false;
                activation.startup.cancel(true);
                activation.events.getQueue().clear();
                activation.events.shutdown();
            }
            WatchHub.get().unregister(registration);
            registration = null;
            SwingUtilities.invokeLater(refreshTimer::stop);
        }

        // A refresh that came due while the panel was hidden is done when it's shown
        void onShown() {
            if (!refreshDeferred) return;
            refreshDeferred = false;
            requestRefresh();
        }

        // Recovers leftover temporaries and fixes the invalid names of the files already in the folder. The browser's
        // own operations are flagged while this runs, so the changes it makes don't trigger refreshes by themselves
        private void validateStartup(Activation activation) {
            browser.beginInternalMutation();
            try {
                String extension = browser.getExtension();
                List<File> candidates = new ArrayList<>();
                synchronized (STARTUP_SCAN_LOCK) {
                    FileOps.recoverTemporaries(dir, file -> {
                        if (strictNaming && FileNameRules.hasExtension(file, extension)) candidates.add(file);
                    });
                }
                StrictNameEnforcer.validateFilesBlocking(panel, candidates, extension);
            } catch (RuntimeException ex) {
                PhotonLog.error("Initial name validation failed for '%s'", dir.getAbsolutePath(), ex);
            } finally {
                browser.endInternalMutation();
            }
            if (activation.live) requestRefresh();
        }

        private void enqueue(Activation activation, Path root, Path changed, PhotonWatchService.ChangeKind kind) {
            try {
                activation.events.execute(() -> handle(activation, root, changed, kind));
            } catch (RejectedExecutionException ignored) {
            }
        }

        // With strict naming, new files and folders get their names checked. A renamed file produces its own events, so
        // the extra listener isn't told about the old name and only a refresh is requested
        private void handle(Activation activation, Path root, Path changed, PhotonWatchService.ChangeKind kind) {
            if (!activation.live) return;
            try {
                File changedFile = changed.toFile();
                if (strictNaming && kind == PhotonWatchService.ChangeKind.CREATE) {
                    if (changedFile.isDirectory()) {
                        validateDirectory(changedFile);
                    } else if (changedFile.isFile() && FileNameRules.hasExtension(changedFile, browser.getExtension())
                            && enforceFileName(changedFile)) {
                        if (activation.live) requestRefresh();
                        return;
                    }
                }
                if (!activation.live) return;
                if (extraListener != null) extraListener.onChange(root, changed, kind);
                requestRefresh();
            } catch (RuntimeException | LinkageError e) {
                PhotonLog.error("Error while handling %s for '%s'", kind, changed, e);
            }
        }

        // Returns true if the file was renamed
        private boolean enforceFileName(File changedFile) {
            FileNameParts parts = FileNameParts.of(changedFile);
            boolean nameAlreadyValid = FileNameRules.isValidStrictFileName(parts.baseName())
                    && parts.extension().equals(browser.getExtension());
            if (nameAlreadyValid) return false;

            FileOps.waitUntilUnlocked(changedFile, UNLOCK_ATTEMPTS, UNLOCK_DELAY_MILLIS);
            File result;
            browser.beginInternalMutation();
            try {
                result = StrictNameEnforcer.enforceValidNameBlocking(panel, changedFile, browser.getExtension());
            } finally {
                browser.endInternalMutation();
            }
            return !FileOps.isSamePathExact(result, changedFile);
        }

        private void validateDirectory(File newDir) {
            browser.beginInternalMutation();
            try {
                StrictNameEnforcer.validateExistingFileNamesBlocking(panel, newDir, browser.getExtension());
            } finally {
                browser.endInternalMutation();
            }
        }

        // Many events lead to one refresh: only the first posts to the event thread, and the timer debounces the rest
        private void requestRefresh() {
            if (refreshPosted.compareAndSet(false, true)) {
                SwingUtilities.invokeLater(() -> {
                    refreshPosted.set(false);
                    if (!active) return;
                    refreshTimer.setInitialDelay(REFRESH_DEBOUNCE_MILLIS);
                    refreshTimer.restart();
                });
            }
        }

        // A hidden panel refreshes later (see onShown), and while the browser suppresses refreshes it tries again
        // shortly
        private void flushRefresh() {
            if (!active) return;
            if (!panel.isShowing()) {
                refreshDeferred = true;
                return;
            }
            if (browser.isWatcherRefreshSuppressed()) {
                refreshTimer.setInitialDelay(REFRESH_RETRY_WHILE_SUPPRESSED_MILLIS);
                refreshTimer.restart();
                return;
            }
            browser.refresh();
        }
    }
}