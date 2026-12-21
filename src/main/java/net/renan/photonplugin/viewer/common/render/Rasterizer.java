package net.renan.photonplugin.viewer.common.render;

import net.renan.photonplugin.viewer.common.model.BlendMode;
import net.renan.photonplugin.viewer.common.render.texture.TintedTexture;

import java.awt.*;
import java.awt.geom.AffineTransform;

// Destination of a Java2DFxRenderer frame. The renderer decides what is drawn and in what order (scene, projection,
// sorting, lighting); the rasterizer only turns it into pixels: SoftRasterizer on the CPU (the reference, available on
// every MCreator version) or the Chromium one on the GPU.
//
// A frame starts with begin and is drawn strictly in this order: backdrop (the background color, then what backdropPen
// draws on it), add (ground glow), triangles, haze (fog and volumetric light), overlayPen; it ends with present. A frame
// that fails midway is abandoned: the next begin starts clean.
public interface Rasterizer {
    // Whether the rasterizer shows the frames on its own; present then needs no destination to copy them to.
    default boolean showsItself() {
        return false;
    }

    // Whether it is worth drawing the next frame now. A rasterizer whose frames are consumed elsewhere answers no until
    // the last one has been taken (slow or hidden consumer), saving the work of frames nobody sees.
    default boolean wantsFrame() {
        return true;
    }

    // Starts a frame filled with the background color (0xRRGGBB).
    void begin(int width, int height, int background);

    // Draws over the background, under the ground glow and the effect (the ground grid).
    Pen backdropPen();

    void add(SceneLighting.Glow ground);

    // A rasterizer that evaluates the lighting itself (on the GPU, cell by cell as SceneLighting does) takes its
    // description instead of the result: it answers true and the glow of the ground (before the triangles) or the haze
    // (after them) is its to draw, nothing included if there is nothing to draw. With false (the default) the caller
    // computes SceneLighting.ground / haze and hands the result to add / haze.
    default boolean lightGround(SceneLighting lighting, PreviewCamera camera) {
        return false;
    }

    default boolean lightHaze(SceneLighting lighting, PreviewCamera camera) {
        return false;
    }

    // Draws a texture tile: the pixels of the outline triangle (x0,y0,x1,y1,x2,y2 in frame coordinates) that placement
    // (texel space to frame) maps inside the texture, blended with blend. Calls for the same triangle share the same
    // outline array.
    void triangle(TintedTexture texture, float[] outline, AffineTransform placement, BlendMode blend);

    // Applies the fog (multiplies the frame by the transmittance) and then the volumetric light (screen of the
    // scattering).
    void haze(SceneLighting.Haze haze);

    // Draws over everything else, haze included (the gizmos).
    Pen overlayPen();

    // Stencil portals, drawn before the other triangles. Mask triangles only mark pixels whose alpha is above
    // cutoff; content triangles only reach pixels where portal id is open (inside) or not (outside); id 0 means it
    // opened nowhere. Calls nest and marks last until the next begin. Only used if drawsPortals is true.
    default boolean drawsPortals() {
        return false;
    }

    default void beginPortalMask(int id, float cutoff) {
    }

    default void endPortalMask() {
    }

    default void beginPortalContent(int id, boolean inside) {
    }

    default void endPortalContent() {
    }

    void present(Graphics2D out);
}
