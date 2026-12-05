package net.renan.photonplugin.viewer.neo.sim.particle;

import net.renan.photonplugin.viewer.common.math.ColorMath;
import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.neo.model.object.ParticleEmitterConfig;

final class ParticleVisuals {
    private ParticleVisuals() {
    }

    static void updateColor(ParticleEmitterConfig config, ParticleState p, double t) {
        if (!config.colorOverLifetime.enable() && !config.colorBySpeed.enable()) {
            return;
        }
        int color = p.initialColor;
        if (config.colorOverLifetime.enable()) {
            color = mulArgb(color, config.colorOverLifetime.getColor(t, p.mem.of("col")));
        }
        if (config.colorBySpeed.enable()) {
            color = mulArgb(color, config.colorBySpeed.getColor(p.speedBlocksPerSecond(), p.mem.of("cbs")));
        }
        p.currentColor = color;
    }

    static void updateSize(ParticleEmitterConfig config, ParticleState p, double t) {
        if (!config.sizeBySpeed.enable() && !config.sizeOverLifetime.enable() && !config.noise.enable()) {
            return;
        }
        Vec3 size = new Vec3(p.initialSize);
        if (config.noise.enable()) {
            size.add(config.noise.getSizeDelta(t, p.mem));
        }
        Vec3 mul = new Vec3(1, 1, 1);
        if (config.sizeBySpeed.enable()) {
            mul.mul(config.sizeBySpeed.getSize(p.speedBlocksPerSecond(), p.mem.of("size-by-speed")));
        }
        if (config.sizeOverLifetime.enable()) {
            mul.mul(config.sizeOverLifetime.getSize(t, p.mem.of("size-over-life")));
        }
        p.currentSize.set(size.mul(mul));
    }

    static void updateRotation(ParticleEmitterConfig config, ParticleState p, double t) {
        if (!config.rotationOverLifetime.enable() && !config.rotationBySpeed.enable() && !config.noise.enable()) {
            return;
        }
        Vec3 rotation = new Vec3(p.initialRotationRad);
        float toRad = (float) (Math.PI / 180.0);
        if (config.rotationOverLifetime.enable() && config.rotationOverLifetime.spinsOwnAxes(config.renderer.renderMode())) {
            rotation.add(config.rotationOverLifetime.getRotationDegrees(t, p.mem).mul(toRad));
        }
        if (config.rotationBySpeed.enable()) {
            rotation.add(config.rotationBySpeed.getRotationDegrees(p.speedBlocksPerSecond(), p.mem).mul(toRad));
        }
        if (config.noise.enable()) {
            rotation.add(config.noise.getRotationDegrees(t, p.mem));
        }
        p.currentRotationRad.set(rotation);
    }

    static void updateLight(ParticleEmitterConfig config, ParticleState p, double t) {
        if (config.lights.enable()) {
            p.blockLight = config.lights.getBlockLight(t, p.mem);
            p.skyLight = config.lights.getSkyLight(t, p.mem);
        } else {
            p.blockLight = 15;
            p.skyLight = 15;
        }
    }

    private static int mulArgb(int a, int b) {
        int oa = Math.round(ColorMath.alpha(a) * ColorMath.alpha(b) / 255f);
        int or = Math.round(ColorMath.red(a) * ColorMath.red(b) / 255f);
        int og = Math.round(ColorMath.green(a) * ColorMath.green(b) / 255f);
        int ob = Math.round(ColorMath.blue(a) * ColorMath.blue(b) / 255f);
        return ColorMath.pack(oa, or, og, ob);
    }
}
