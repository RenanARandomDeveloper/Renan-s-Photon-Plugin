package net.renan.photonplugin.ui.browser.grid;

import net.renan.photonplugin.ui.browser.component.Gfx;

import javax.swing.*;
import java.awt.*;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;

final class FolderIcon implements Icon {

    private static final double BASE_SIZE = 64.0;
    private static final Color BACK = new Color(0xC58A24);
    private static final Color FRONT_TOP = new Color(0xF7CD67);
    private static final Color FRONT_BOTTOM = new Color(0xE6A93A);
    private static final Color HIGHLIGHT = new Color(255, 255, 255, 95);
    private static final Color OUTLINE = new Color(0x8A, 0x5C, 0x0E, 80);
    private static final Stroke HIGHLIGHT_STROKE = new BasicStroke(1.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
    private static final Stroke OUTLINE_STROKE = new BasicStroke(1f);
    private static final RoundRectangle2D FRONT_SHAPE = new RoundRectangle2D.Float(4, 22, 56, 34, 8, 8);
    private static final GradientPaint FRONT_PAINT = new GradientPaint(0, 22, FRONT_TOP, 0, 56, FRONT_BOTTOM);
    private static final Path2D BACK_SHAPE = backShape();

    private final int size;

    FolderIcon(int size) {
        this.size = size;
    }

    private static Path2D backShape() {
        Path2D back = new Path2D.Float();
        back.moveTo(4, 15);
        back.quadTo(4, 9, 10, 9);
        back.lineTo(23, 9);
        back.quadTo(26.5, 9, 28.5, 12);
        back.lineTo(31, 15.5);
        back.lineTo(54, 15.5);
        back.quadTo(60, 15.5, 60, 21.5);
        back.lineTo(60, 50);
        back.quadTo(60, 56, 54, 56);
        back.lineTo(10, 56);
        back.quadTo(4, 56, 4, 50);
        back.closePath();
        return back;
    }

    @Override
    public void paintIcon(Component c, Graphics g, int x, int y) {
        Gfx.crisp(g, g2 -> {
            g2.translate(x, y);
            g2.scale(size / BASE_SIZE, size / BASE_SIZE);

            g2.setColor(BACK);
            g2.fill(BACK_SHAPE);

            g2.setPaint(FRONT_PAINT);
            g2.fill(FRONT_SHAPE);

            g2.setColor(HIGHLIGHT);
            g2.setStroke(HIGHLIGHT_STROKE);
            g2.drawLine(10, 24, 54, 24);

            g2.setColor(OUTLINE);
            g2.setStroke(OUTLINE_STROKE);
            g2.draw(FRONT_SHAPE);
        });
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
