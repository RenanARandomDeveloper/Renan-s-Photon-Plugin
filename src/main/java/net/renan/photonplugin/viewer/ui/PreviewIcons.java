package net.renan.photonplugin.viewer.ui;

import javax.swing.*;
import java.awt.*;
import java.awt.geom.Path2D;

final class PreviewIcons {
    private static final int SIZE = 14;
    private static final BasicStroke STROKE = new BasicStroke(1f);

    private PreviewIcons() {
    }

    static Icon fullscreen(Color color) {
        return glyph(color, new int[][]{{1, 5, 1, 1, 5, 1}, {8, 1, 12, 1, 12, 5}, {1, 8, 1, 12, 5, 12}, {8, 12, 12, 12, 12, 8}});
    }

    static Icon exitFullscreen(Color color) {
        return glyph(color, new int[][]{{1, 5, 5, 5, 5, 1}, {8, 1, 8, 5, 12, 5}, {1, 8, 5, 8, 5, 12}, {8, 12, 8, 8, 12, 8}});
    }

    static Icon restore(Color color) {
        return glyph(color, new int[][]{{4, 4, 4, 1, 12, 1, 12, 9, 9, 9}, {1, 4, 9, 4, 9, 12, 1, 12, 1, 4}});
    }

    private static Icon glyph(Color color, int[][] lines) {
        Path2D.Float path = new Path2D.Float();
        for (int[] line : lines) {
            path.moveTo(line[0], line[1]);
            for (int i = 2; i < line.length; i += 2) {
                path.lineTo(line[i], line[i + 1]);
            }
        }
        return new Glyph(path, color);
    }

    private record Glyph(Path2D path, Color color) implements Icon {
        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            boolean iconOnly = c instanceof AbstractButton button && (button.getText() == null || button.getText().isEmpty());
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setColor(c != null && !c.isEnabled() ? color.darker().darker() : color);
            g2.setStroke(STROKE);
            g2.translate((iconOnly ? (c.getWidth() - SIZE) / 2 : x) + 0.5, (iconOnly ? (c.getHeight() - SIZE) / 2 : y) + 0.5);
            g2.draw(path);
            g2.dispose();
        }

        @Override
        public int getIconWidth() {
            return SIZE;
        }

        @Override
        public int getIconHeight() {
            return SIZE;
        }
    }
}
