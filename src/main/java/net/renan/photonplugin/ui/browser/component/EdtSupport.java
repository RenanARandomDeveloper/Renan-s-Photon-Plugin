package net.renan.photonplugin.ui.browser.component;

import net.renan.photonplugin.io.PhotonLog;

import javax.swing.*;
import java.awt.*;
import java.lang.reflect.InvocationTargetException;
import java.util.Map;
import java.util.Objects;
import java.util.WeakHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.function.Supplier;

// Helpers for showing UI from background threads (they block until the event thread is done) and for running file work
// off the event thread.
public final class EdtSupport {

    // Whether the last onEdt call on this thread failed, to tell it from a task that legitimately returned null
    private static final ThreadLocal<Boolean> LAST_CALL_FAILED = ThreadLocal.withInitial(() -> false);
    // Windows currently showing the wait cursor, with the cursor to restore. Guarded by itself
    private static final Map<Component, BusyCursor> BUSY = new WeakHashMap<>();

    private EdtSupport() {
    }

    // Runs the task on the event thread and waits for it. Returns null if it threw or the thread was interrupted;
    // isAborted() tells that apart from a task that returned null
    public static <T> T onEdt(Supplier<T> task) {
        LAST_CALL_FAILED.set(false);
        if (SwingUtilities.isEventDispatchThread()) {
            return task.get();
        }
        FutureTask<T> future = new FutureTask<>(task::get);
        try {
            SwingUtilities.invokeAndWait(future);
            return future.get();
        } catch (InterruptedException ie) {
            future.cancel(false);
            Thread.currentThread().interrupt();
        } catch (InvocationTargetException | ExecutionException e) {
            PhotonLog.error("Error while showing a dialog from a background task", e.getCause());
        }
        LAST_CALL_FAILED.set(true);
        return null;
    }

    // For option dialogs: a failed call counts as if the user closed the dialog
    public static int onEdtChoice(Supplier<Integer> task) {
        Integer result = onEdt(task);
        return result != null ? result : JOptionPane.CLOSED_OPTION;
    }

    // True if this thread was interrupted or its last onEdt call failed. Batch operations check it to stop asking the
    // user
    public static boolean isAborted() {
        return Thread.currentThread().isInterrupted() || LAST_CALL_FAILED.get();
    }

    public static void onEdtVoid(Runnable task) {
        onEdt(() -> {
            task.run();
            return null;
        });
    }

    // Runs ioWork off the event thread with the wait cursor on the window, then onDone on the event thread (also when
    // the work failed or couldn't be started)
    public static void runFileTaskInBackground(Component parent, Runnable ioWork, Runnable onDone) {
        Component cursorTarget = parent == null ? null : Objects.requireNonNullElse(SwingUtilities.getRoot(parent), parent);
        setBusy(cursorTarget, true);
        try {
            new SwingWorker<Void, Void>() {
                @Override
                protected Void doInBackground() {
                    ioWork.run();
                    return null;
                }

                @Override
                protected void done() {
                    setBusy(cursorTarget, false);
                    try {
                        get();
                    } catch (Exception ex) {
                        PhotonLog.error("Unexpected error during background file operation", ex);
                    }
                    onDone.run();
                }
            }.execute();
        } catch (RuntimeException ex) {
            setBusy(cursorTarget, false);
            PhotonLog.error("Could not start a background file operation", ex);
            onDone.run();
        }
    }

    // Counted per window: the wait cursor goes on with the first task and the original one comes back when the last ends
    private static void setBusy(Component target, boolean busy) {
        if (target == null) return;
        Cursor cursor = null;
        synchronized (BUSY) {
            if (busy) {
                BusyCursor entry = BUSY.computeIfAbsent(target, t -> new BusyCursor(t.getCursor()));
                if (entry.holders++ == 0) {
                    cursor = Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR);
                }
            } else {
                BusyCursor entry = BUSY.get(target);
                if (entry != null && --entry.holders == 0) {
                    BUSY.remove(target);
                    cursor = entry.original;
                }
            }
        }
        if (cursor != null) {
            target.setCursor(cursor);
        }
    }

    private static final class BusyCursor {
        private final Cursor original;
        private int holders;

        private BusyCursor(Cursor original) {
            this.original = original;
        }
    }
}