package net.renan.photonplugin.viewer.neo.render;

import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.common.model.RenderSettings;
import net.renan.photonplugin.viewer.common.render.Java2DFxRenderer;
import net.renan.photonplugin.viewer.common.render.Pen;
import net.renan.photonplugin.viewer.common.render.PreviewCamera;
import net.renan.photonplugin.viewer.common.render.RenderItem;
import net.renan.photonplugin.viewer.common.render.ground.GroundExtent;

import java.awt.geom.Ellipse2D;

public record NeoForceFieldItem(Vec3 center, float endRange, float depthKey) implements RenderItem {
    @Override
    public RenderSettings renderSettings() {
        return RenderSettings.DEFAULT;
    }

    @Override
    public String passKind() {
        return "gizmo";
    }

    @Override
    public void measure(GroundExtent extent) {
        extent.include(center);
    }

    @Override
    public boolean overlay() {
        return true;
    }

    @Override
    public void draw(Java2DFxRenderer renderer, Pen pen, int width, int height, PreviewCamera camera) {
        PreviewCamera.Projected projected = camera.project(center, width, height);
        if (projected == null) {
            return;
        }
        float screenRadius = endRange * projected.scale();
        Ellipse2D circle = new Ellipse2D.Float(projected.x() - screenRadius, projected.y() - screenRadius, screenRadius * 2, screenRadius * 2);
        pen.stroke(circle, 0x63d0ff, 0.5f, 1.2f);
    }
}
