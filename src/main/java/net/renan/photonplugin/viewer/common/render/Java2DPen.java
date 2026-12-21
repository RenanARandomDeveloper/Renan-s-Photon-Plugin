package net.renan.photonplugin.viewer.common.render;

import java.awt.*;

// Pen that draws directly on a Java2D surface.
public final class Java2DPen implements Pen {
    private final Graphics2D g2;
    private BasicStroke stroke = new BasicStroke(1f);

    public Java2DPen(Graphics2D g2) {
        this.g2 = g2;
    }

    @Override
    public void stroke(Shape shape, int rgb, float alpha, float width) {
        paint(rgb, alpha);
        if (stroke.getLineWidth() != width) {
            stroke = new BasicStroke(width);
        }
        g2.setStroke(stroke);
        g2.draw(shape);
    }

    @Override
    public void fill(Shape shape, int rgb, float alpha) {
        paint(rgb, alpha);
        g2.fill(shape);
    }

    private void paint(int rgb, float alpha) {
        g2.setComposite(alpha >= 1f ? AlphaComposite.SrcOver : AlphaComposite.getInstance(AlphaComposite.SRC_OVER, alpha));
        g2.setColor(new Color(rgb));
    }
}
