package net.renan.photonplugin.ui;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.MouseWheelEvent;
import java.util.function.Predicate;

// Small Swing helpers shared by the workspace menu and the resource menus.
public final class UiUtils {

    private UiUtils() {
    }

    public static Action action(Runnable runnable) {
        return new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                runnable.run();
            }
        };
    }

    // Ctrl on Windows and Linux, Cmd on macOS.
    public static int shortcutMask() {
        try {
            return Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        } catch (HeadlessException e) {
            return InputEvent.CTRL_DOWN_MASK;
        }
    }

    // The mouse wheel moves a single selected row (or picks the first or last one when nothing is selected) one row per
    // notch, and keeps it visible. With several rows selected, or at either end, the wheel scrolls as usual.
    public static void wheelSelection(JList<?> list, Predicate<MouseWheelEvent> active) {
        double[] pending = new double[1];
        list.addMouseWheelListener(e -> {
            int size = list.getModel().getSize();
            int selected = list.getMinSelectionIndex();
            if (size == 0 || !list.isEnabled() || !active.test(e) || selected != list.getMaxSelectionIndex()) {
                return;
            }
            pending[0] += e.getPreciseWheelRotation();
            int steps = (int) pending[0];
            if (steps == 0) {
                e.consume();
                return;
            }
            pending[0] -= steps;
            int next = Math.clamp(selected < 0 ? (steps > 0 ? 0 : size - 1) : selected + steps, 0, size - 1);
            if (next == selected) {
                return;
            }
            list.setSelectedIndex(next);
            list.ensureIndexIsVisible(next);
            e.consume();
        });
    }

    // For text that goes into a label with HTML rendering on.
    public static String escapeHtml(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}