package net.renan.photonplugin.viewer.common.render;

import net.renan.photonplugin.viewer.common.model.BlendMode;
import net.renan.photonplugin.viewer.common.render.texture.TintedTexture;

import java.awt.*;
import java.awt.geom.AffineTransform;

// Destination of a Java2DFxRenderer frame. The renderer decides what is drawn and in what order (scene, projection,
// sorting, lighting); the rasterizer only turns it into pixels: SoftRasterizer on the CPU (the reference, available on
// every MCreator version) or the Chromium one on the GPU.
//
// A frame starts with begin and is drawn strictly in this order: backdrop, add (ground glow), triangles, haze (fog and
// volumetric light), overlay; it ends with present. A frame that fails midway is abandoned: the next begin starts
// clean.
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

    Graphics2D begin(int width, int height);

    void add(SceneLighting.Glow ground);

    // Draws a texture tile: the pixels of the outline triangle (x0,y0,x1,y1,x2,y2 in frame coordinates) that placement
    // (texel space to frame) maps inside the texture, blended with blend. Calls for the same triangle share the same
    // outline array.
    void triangle(TintedTexture texture, float[] outline, AffineTransform placement, BlendMode blend);

    // Applies the fog (multiplies the frame by the transmittance) and then the volumetric light (screen of the
    // scattering).
    void haze(SceneLighting.Haze haze);

    Graphics2D overlay();

    // Stencil portals, drawn before the frame's other triangles. A portal is opened by the triangles
    // drawn between beginPortalMask and endPortalMask: nothing of them reaches the frame, they only mark the pixels
    // where the alpha they draw is above cutoff (a later mask of the same id adds to it). The triangles drawn between
    // beginPortalContent and endPortalContent only reach the pixels where portal id is open (inside) or is not (outside);
    // id 0 stands for a portal that opened nowhere. Calls nest properly and the marks last until the next begin. A
    // rasterizer that answers false to drawsPortals is not given any of these.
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
