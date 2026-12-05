package net.renan.photonplugin.ui.browser.component;

import javax.swing.*;
import java.awt.*;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;

public final class Glyphs {

    private Glyphs() {
    }

    public static Icon icon(Kind kind, int size, Color color) {
        return new GlyphIcon(kind, size, color);
    }

    public static void paint(Graphics2D g2, Kind kind, float x, float y, float size, Color color) {
        g2.setColor(color);
        g2.setStroke(new BasicStroke(Math.max(1.2f, size * 0.13f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        switch (kind) {
            case CHEVRON_LEFT -> g2.draw(polyline(x, y, size, 0.62f, 0.2f, 0.34f, 0.5f, 0.62f, 0.8f));
            case CHEVRON_RIGHT -> g2.draw(polyline(x, y, size, 0.38f, 0.2f, 0.66f, 0.5f, 0.38f, 0.8f));
            case CHEVRON_DOWN -> g2.draw(polyline(x, y, size, 0.2f, 0.38f, 0.5f, 0.66f, 0.8f, 0.38f));
            case CHECK -> g2.draw(polyline(x, y, size, 0.22f, 0.52f, 0.43f, 0.72f, 0.78f, 0.3f));
            case CLEAR -> {
                g2.draw(new Line2D.Float(x + size * 0.28f, y + size * 0.28f, x + size * 0.72f, y + size * 0.72f));
                g2.draw(new Line2D.Float(x + size * 0.72f, y + size * 0.28f, x + size * 0.28f, y + size * 0.72f));
            }
            case SEARCH -> {
                g2.draw(new Ellipse2D.Float(x + size * 0.14f, y + size * 0.14f, size * 0.5f, size * 0.5f));
                g2.draw(new Line2D.Float(x + size * 0.6f, y + size * 0.6f, x + size * 0.86f, y + size * 0.86f));
            }
            case FUNNEL ->
                    g2.fill(polygon(x, y, size, 0.12f, 0.2f, 0.88f, 0.2f, 0.58f, 0.54f, 0.58f, 0.84f, 0.42f, 0.74f, 0.42f, 0.54f));
        }
    }

    private static Path2D polyline(float x, float y, float size, float... points) {
        Path2D path = new Path2D.Float();
        path.moveTo(x + size * points[0], y + size * points[1]);
        for (int i = 2; i < points.length; i += 2) {
            path.lineTo(x + size * points[i], y + size * points[i + 1]);
        }
        return path;
    }

    private static Path2D polygon(float x, float y, float size, float... points) {
        Path2D path = polyline(x, y, size, points);
        path.closePath();
        return path;
    }

    public enum Kind {
        CHEVRON_LEFT, CHEVRON_RIGHT, CHEVRON_DOWN, SEARCH, CLEAR, FUNNEL, CHECK
    }

    private record GlyphIcon(Kind kind, int size, Color color) implements Icon {

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            Gfx.crisp(g, g2 -> paint(g2, kind, x, y, size, color));
        }

        @Override
        public int getIconWidth() {
            return size;
        }

        @Override
        public int getIconHeight() {
            return size;
        }
    }
}
