package net.renan.photonplugin.viewer.forge.particle;

import net.renan.photonplugin.viewer.common.math.Quat;
import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.common.model.IMaterial;
import net.renan.photonplugin.viewer.common.model.UvRect;
import net.renan.photonplugin.viewer.common.render.RenderItem;
import net.renan.photonplugin.viewer.forge.config.ForgeConfig;
import net.renan.photonplugin.viewer.forge.object.FParticleEmitter;
import net.renan.photonplugin.viewer.forge.sim.FCtx;
import net.renan.photonplugin.viewer.forge.support.FUtil;

final class FTileRender {
    private FTileRender() {
    }

    private static Quat modeQuaternion(ForgeConfig.ParticleCfg config, FCtx ctx) {
        return switch (config.renderer.renderMode) {
            case Billboard -> ctx.cameraRotation.copy();
            case Horizontal -> Quat.rotationX((float) Math.toRadians(90));
            case Vertical, Model -> Quat.identity();
            case VerticalBillboard -> Quat.rotationY((float) (ctx.yaw + Math.PI));
        };
    }

    static void gather(FTile tile, FCtx ctx) {
        ForgeConfig.ParticleCfg config = tile.config;
        FParticleEmitter emitter = tile.emitter;
        if (tile.delay > 0 || !emitter.isVisible()) {
            return;
        }
        IMaterial material = config.material.material;
        if (material == null) {
            return;
        }
        float partial = ctx.partial;
        Vec3 center = tile.getLocalPos(partial);
        center = tile.spaceTransform().transformPosition(center);

        float[] color = tile.getRealColor(partial);
        int light = tile.getRealLight(partial);
        int sky = FUtil.skyOf(light);
        int block = FUtil.blockOf(light);
        Vec3 rotation = tile.getRealRotation(partial);
        Vec3 size = tile.getRealSize(partial);
        UvRect uv = tile.getRealUVs(partial);
        ForgeConfig.RenderMode mode = config.renderer.renderMode;
        var settings = FCtx.settings(config.renderer, config.material);
        float depth = ctx.distance(center);

        if (mode == ForgeConfig.RenderMode.Model) {
            gatherCube(config, ctx, center, rotation, size, color, sky, block, uv, material, settings, depth);
            return;
        }

        Quat quaternion = modeQuaternion(config, ctx);
        if (rotation.x != 0 || rotation.y != 0 || rotation.z != 0) {
            quaternion = quaternion.multiply(Quat.rotationXYZ(rotation.x, rotation.y, rotation.z));
        }
        Vec3 scale = tile.spaceScale();
        Vec3[] corners = {new Vec3(-1, -1, 0), new Vec3(-1, 1, 0), new Vec3(1, 1, 0), new Vec3(1, -1, 0)};
        for (Vec3 corner : corners) {
            corner.mul(size.x, size.y, size.z);
            Vec3 rotated = quaternion.rotate(corner);
            rotated.mul(scale).add(center);
            corner.set(rotated);
        }
        ctx.items.add(new RenderItem.QuadItem(corners[0], corners[1], corners[2], corners[3], uv,
                FUtil.argb(color[0], color[1], color[2], color[3]), block, sky, material, config.material.blendMode,
                config.material.cull, settings, depth));
    }

    private static void gatherCube(ForgeConfig.ParticleCfg config, FCtx ctx, Vec3 center, Vec3 rotation, Vec3 size, float[] color, int sky, int block, UvRect uv,
                                   IMaterial material, net.renan.photonplugin.viewer.common.model.RenderSettings settings,
                                   float depth) {
        Quat q = Quat.rotationXYZ(rotation.x, rotation.y, rotation.z);
        boolean shade = config.renderer.shade;

        float[][][] faces = {
                {{0, 0, 0}, {0, 1, 0}, {1, 1, 0}, {1, 0, 0}},
                {{1, 0, 1}, {1, 1, 1}, {0, 1, 1}, {0, 0, 1}},
                {{0, 0, 1}, {0, 1, 1}, {0, 1, 0}, {0, 0, 0}},
                {{1, 0, 0}, {1, 1, 0}, {1, 1, 1}, {1, 0, 1}},
                {{1, 1, 1}, {1, 1, 0}, {0, 1, 0}, {0, 1, 1}},
                {{1, 0, 0}, {1, 0, 1}, {0, 0, 1}, {0, 0, 0}},
        };
        float[] brightness = {0.8f, 0.8f, 0.6f, 0.6f, 0.9f, 0.9f};
        for (int f = 0; f < faces.length; f++) {
            Vec3[] v = new Vec3[4];
            for (int i = 0; i < 4; i++) {
                float[] p = faces[f][i];
                Vec3 local = new Vec3((p[0] - 0.5f) * size.x, (p[1] - 0.5f) * size.y, (p[2] - 0.5f) * size.z);
                v[i] = q.rotate(local).add(center);
            }
            float shadeFactor = shade ? brightness[f] : 1f;
            ctx.items.add(new RenderItem.QuadItem(v[0], v[1], v[2], v[3], uv,
                    FUtil.argb(color[0] * shadeFactor, color[1] * shadeFactor, color[2] * shadeFactor, color[3]),
                    block, sky, material, config.material.blendMode, config.material.cull, settings, depth));
        }
    }
}
