package net.renan.photonplugin.ui.workspace.util;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;

public final class SwingWorkers {
    private static final String BUSY = "photon.busy";

    private SwingWorkers() {
    }

    public static boolean isBusy(RootPaneContainer owner) {
        return owner.getRootPane().getClientProperty(BUSY) != null;
    }

    // Runs task off the EDT while the dialog is locked (buttons/lists disabled, wait cursor).
    public static <T> void run(RootPaneContainer owner, Callable<T> task, Consumer<T> onSuccess,
                               Consumer<Exception> onFailure) {
        if (isBusy(owner)) {
            return;
        }
        JRootPane root = owner.getRootPane();
        root.putClientProperty(BUSY, Boolean.TRUE);
        root.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        List<Component> locked = new ArrayList<>();
        lock(owner.getContentPane(), locked);

        new SwingWorker<T, Void>() {
            @Override
            protected T doInBackground() throws Exception {
                return task.call();
            }

            @Override
            protected void done() {
                root.putClientProperty(BUSY, null);
                root.setCursor(null);
                locked.forEach(c -> c.setEnabled(true));
                try {
                    onSuccess.accept(get());
                } catch (ExecutionException e) {
                    onFailure.accept(e.getCause() instanceof Exception cause ? cause : e);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }.execute();
    }

    private static void lock(Container parent, List<Component> locked) {
        for (Component c : parent.getComponents()) {
            switch (c) {
                case JScrollBar ignored -> { // leave the scrollbar's inner arrow buttons alone
                }
                case AbstractButton b when b.isEnabled() -> disable(b, locked);
                case JList<?> l when l.isEnabled() -> disable(l, locked);
                case Container k -> lock(k, locked);
                default -> {
                }
            }
        }
    }

    private static void disable(Component c, List<Component> locked) {
        c.setEnabled(false);
        locked.add(c);
    }
}
