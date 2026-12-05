package net.renan.photonplugin.ui.browser.component;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.function.Consumer;

public final class Gfx {

    private Gfx() {
    }

    public static void paint(Graphics g, Consumer<Graphics2D> body) {
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            body.accept(g2);
        } finally {
            g2.dispose();
        }
    }

    public static void smooth(Graphics g, Consumer<Graphics2D> body) {
        paint(g, g2 -> {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            body.accept(g2);
        });
    }

    public static void crisp(Graphics g, Consumer<Graphics2D> body) {
        smooth(g, g2 -> {
            g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            body.accept(g2);
        });
    }

    public static void onHover(JComponent component, Consumer<Boolean> state) {
        component.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseEntered(MouseEvent e) {
                state.accept(true);
                component.repaint();
            }

            @Override
            public void mouseExited(MouseEvent e) {
                state.accept(false);
                component.repaint();
            }
        });
    }
}
