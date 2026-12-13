package net.renan.photonplugin.viewer.forge.sim;

import net.renan.photonplugin.viewer.common.math.Quat;
import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.common.model.RenderSettings;
import net.renan.photonplugin.viewer.common.render.PreviewCamera;
import net.renan.photonplugin.viewer.common.render.RenderItem;
import net.renan.photonplugin.viewer.forge.config.ForgeConfig;

import java.util.ArrayList;
import java.util.List;

// What the objects need to describe one frame: the camera vectors, the part of the tick being drawn, and the list the
// render items go into.
public final class FCtx {
    public final List<RenderItem> items = new ArrayList<>();
    public final PreviewCamera camera;
    public final Vec3 camPos;
    public final Vec3 right;
    public final Vec3 up;
    public final Vec3 forward;
    public final float yaw;
    public final float partial;

    public final Quat cameraRotation;

    public FCtx(PreviewCamera camera, float partial) {
        this.camera = camera;
        this.partial = partial;
        this.camPos = camera.position();
        this.right = camera.right();
        this.up = camera.up();
        this.forward = camera.forward();
        this.yaw = camera.yawRadians();
        this.cameraRotation = Quat.fromBasis(right.copy().negate(), up.copy(), forward.copy());
    }

    // Only the opaque layer is opaque; the rest is translucent. Items are sorted by distance only when the material
    // writes depth.
    public static RenderSettings settings(ForgeConfig.RendererCfg renderer, ForgeConfig.MaterialCfg material) {
        RenderSettings.Layer layer = renderer.layer == ForgeConfig.Layer.Opaque
                ? RenderSettings.Layer.OPAQUE : RenderSettings.Layer.TRANSLUCENT;

        RenderSettings.VertexSorting sorting = material.depthMask
                ? RenderSettings.VertexSorting.DISTANCE : RenderSettings.VertexSorting.NONE;
        return new RenderSettings(layer, 0, sorting);
    }

    public float distance(Vec3 p) {
        float dx = p.x - camPos.x;
        float dy = p.y - camPos.y;
        float dz = p.z - camPos.z;
        return (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
    }
}
