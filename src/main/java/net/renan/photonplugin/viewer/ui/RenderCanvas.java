package net.renan.photonplugin.viewer.ui;

import net.mcreator.ui.init.L10N;
import net.renan.photonplugin.viewer.common.render.PreviewCamera;
import net.renan.photonplugin.viewer.common.render.Rasterizer;
import net.renan.photonplugin.viewer.common.render.SoftRasterizer;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

// The CPU surface: shows the frames of the SoftRasterizer in a Swing panel and turns mouse gestures into camera moves.
// Dragging orbits, a right drag or Shift + drag pans, the wheel zooms and a double click resets the view.
@SuppressWarnings("serial")
final class RenderCanvas extends JPanel implements PreviewSurface {
    static final Color BACKGROUND = new Color(0x2b2f36);
    private static final Color MESSAGE_COLOR = new Color(0xa8adb5);
    private static final Color HINT_COLOR = new Color(255, 255, 255, 110);
    private static final Color BADGE_COLOR = new Color(255, 255, 255, 170);

    private final String hint = L10N.t("plugin.photon.resourcemenu.fx.viewer.controls_hint");
    private final String pausedBadge = L10N.t("plugin.photon.resourcemenu.fx.viewer.paused_badge");
    private String message;
    private BufferedImage frame;
    private boolean paused;

    RenderCanvas(PreviewCamera camera, String initialMessage) {
        message = initialMessage;
        setOpaque(true);
        setBackground(BACKGROUND);
        MouseAdapter mouse = new MouseAdapter() {
            private int lastX;
            private int lastY;

            @Override
            public void mousePressed(MouseEvent e) {
                lastX = e.getX();
                lastY = e.getY();
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() >= 2) {
                    camera.resetView();
                }
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                int dx = e.getX() - lastX;
                int dy = e.getY() - lastY;
                lastX = e.getX();
                lastY = e.getY();
                if (e.isShiftDown() || SwingUtilities.isRightMouseButton(e)) {
                    camera.pan(dx, dy);
                } else {
                    camera.orbit(-dx, dy);
                }
            }

            @Override
            public void mouseWheelMoved(MouseWheelEvent e) {
                camera.zoom(e.getWheelRotation());
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
        addMouseWheelListener(mouse);
    }

    private static List<String> wrap(FontMetrics metrics, String text, int maxWidth) {
        List<String> lines = new ArrayList<>();
        String line = "";
        for (String word : text.split(" ")) {
            String candidate = line.isEmpty() ? word : line + " " + word;
            if (metrics.stringWidth(candidate) > maxWidth && !line.isEmpty()) {
                lines.add(line);
                line = word;
            } else {
                line = candidate;
            }
        }
        if (!line.isEmpty()) {
            lines.add(line);
        }
        return lines;
    }

    @Override
    public JComponent component() {
        return this;
    }

    @Override
    public Rasterizer newRasterizer() {
        return new SoftRasterizer();
    }

    @Override
    public void showMessage(String text) {
        message = text;
        frame = null;
        repaint();
    }

    @Override
    public void showScene() {
        message = null;
        repaint();
    }

    @Override
    public void showFrame(BufferedImage image) {
        frame = image;
        repaint();
    }

    @Override
    public void setPaused(boolean paused) {
        this.paused = paused;
        repaint();
    }

    // A message replaces the frame; the paused badge and the controls hint are drawn over it.
    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            if (message == null && frame != null) {
                g2.drawImage(frame, 0, 0, null);
            }
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            if (message != null) {
                drawMessage(g2);
                return;
            }
            if (paused) {
                g2.setFont(getFont().deriveFont(Font.BOLD, 11f));
                g2.setColor(BADGE_COLOR);
                g2.drawString(pausedBadge, (float) (getWidth() - g2.getFontMetrics().getStringBounds(pausedBadge, g2).getWidth()) - 8f, 16f);
            }
            g2.setFont(getFont().deriveFont(Font.PLAIN, 10f));
            g2.setColor(HINT_COLOR);
            g2.drawString(hint, 8, getHeight() - 8);
        } finally {
            g2.dispose();
        }
    }

    private void drawMessage(Graphics2D g2) {
        g2.setColor(MESSAGE_COLOR);
        g2.setFont(getFont().deriveFont(Font.PLAIN, 12f));
        FontMetrics metrics = g2.getFontMetrics();
        List<String> lines = wrap(metrics, message, Math.max(60, getWidth() - 32));
        int y = (getHeight() - metrics.getHeight() * lines.size()) / 2 + metrics.getAscent();
        for (String line : lines) {
            g2.drawString(line, (int) ((getWidth() - metrics.getStringBounds(line, g2).getWidth()) / 2), y);
            y += metrics.getHeight();
        }
    }
}
