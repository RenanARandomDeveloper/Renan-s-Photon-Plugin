package net.renan.photonplugin.viewer.common.render;

import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.common.model.BlendMode;
import net.renan.photonplugin.viewer.common.model.IMaterial;
import net.renan.photonplugin.viewer.common.model.RenderSettings;
import net.renan.photonplugin.viewer.common.model.UvRect;
import net.renan.photonplugin.viewer.common.render.ground.GroundExtent;

import java.awt.*;

public interface RenderItem {
    float depthKey();

    RenderSettings renderSettings();

    String passKind();

    default IMaterial material() {
        return null;
    }

    default BlendMode blendMode() {
        return null;
    }

    // Overlay items (the gizmos of colliders, lights, fog volumes and force fields) are not part of the effect: they
    // are drawn last, over the haze, farthest first.
    default boolean overlay() {
        return false;
    }

    // An item that draws itself but through the renderer's own rasterizer: it gets no overlay graphics to draw on.
    default boolean drawsThroughRenderer() {
        return false;
    }

    default void draw(Java2DFxRenderer renderer, Graphics2D g2, int width, int height, PreviewCamera camera) {
        throw new UnsupportedOperationException(getClass().getName() + " must implement draw()");
    }

    // Reports the item's points, so the ground can be sized to the effect.
    default void measure(GroundExtent extent) {
    }

    record RibbonSegmentItem(Vec3 a, Vec3 b, float widthA, float widthB, int colorA, int colorB, int blockLight,
                             int skyLight, IMaterial material, BlendMode blendMode, UvRect uv,
                             RenderSettings renderSettings,
                             Vec3 bitangentA, Vec3 bitangentB, float depthKey) implements RenderItem {
        @Override
        public String passKind() {
            return "ribbon";
        }

        @Override
        public void measure(GroundExtent extent) {
            extent.include(a);
            extent.include(b);
        }
    }

    record MeshTriangleItem(Vec3 a, Vec3 b, Vec3 c, float ua, float va, float ub, float vb, float uc, float vc,
                            int color, int blockLight, int skyLight, IMaterial material, BlendMode blendMode,
                            RenderSettings renderSettings, float depthKey) implements RenderItem {
        @Override
        public String passKind() {
            return "mesh";
        }

        @Override
        public void measure(GroundExtent extent) {
            extent.include(a);
            extent.include(b);
            extent.include(c);
        }
    }

    record QuadItem(Vec3 v0, Vec3 v1, Vec3 v2, Vec3 v3, UvRect uv, int color, int blockLight, int skyLight,
                    IMaterial material, BlendMode blendMode, boolean cull, RenderSettings renderSettings,
                    float depthKey) implements RenderItem {
        @Override
        public String passKind() {
            return "quad";
        }

        @Override
        public void measure(GroundExtent extent) {
            extent.include(v0);
            extent.include(v1);
            extent.include(v2);
            extent.include(v3);
        }
    }
}
