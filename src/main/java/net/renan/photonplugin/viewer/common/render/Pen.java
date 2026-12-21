package net.renan.photonplugin.viewer.common.render;

import java.awt.*;

// What the ground grid and the gizmos draw with: anti-aliased lines and filled shapes over the frame, described as
// geometry in frame pixels (x right, y down). The CPU rasterizer paints them with Java2D; the Chromium one sends them
// to the page as vector commands, so none of it is rasterized in Java.
public interface Pen {
    // Draws nothing: where a drawing has no destination (the masks of a stencil portal give nothing to draw on).
    Pen NONE = new Pen() {
        @Override
        public void stroke(Shape shape, int rgb, float alpha, float width) {
        }

        @Override
        public void fill(Shape shape, int rgb, float alpha) {
        }
    };

    // The outline of shape as a line width pixels wide (square caps, mitered joins), color rgb (0xRRGGBB) blended
    // over the frame with the given opacity (0..1).
    void stroke(Shape shape, int rgb, float alpha, float width);

    // The inside of shape, which must be convex, in color rgb blended with the given opacity (0..1).
    void fill(Shape shape, int rgb, float alpha);
}
