package net.renan.photonplugin.viewer.neo.sim.particle;

import net.renan.photonplugin.viewer.common.math.ColorMath;
import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.neo.model.module.RotationBySpeed;
import net.renan.photonplugin.viewer.neo.model.module.RotationOverLifetime;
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
        Vec3 mul = new Vec3(1, 1, 1);
        if (config.noise.isLegacy()) {
            size.add(config.noise.getSizeDelta(t, p.mem));
        } else if (config.noise.isField()) {
            mul.mul(Math.max(0f, 1f + config.noise.fieldSizeAmount(t, p.mem, p.noiseField.x)));
        }
        if (config.sizeBySpeed.enable()) {
            mul.mul(config.sizeBySpeed.getSize(p.speedBlocksPerSecond(), p.mem.of("size-by-speed")));
        }
        if (config.sizeOverLifetime.enable()) {
            mul.mul(config.sizeOverLifetime.getSize(t, p.mem.of("size-over-life")));
        }
        p.currentSize.set(size.mul(mul));
    }

    static void updateRotation(ParticleEmitterConfig config, ParticleState p, double t) {
        boolean hasAccum = p.accumRotRad.x != 0f || p.accumRotRad.y != 0f || p.accumRotRad.z != 0f;
        if (!hasAccum && !config.rotationOverLifetime.enable() && !config.rotationBySpeed.enable() && !config.noise.enable()) {
            return;
        }
        Vec3 rotation = new Vec3(p.initialRotationRad).add(p.accumRotRad);
        float toRad = (float) (Math.PI / 180.0);
        RotationOverLifetime rol = config.rotationOverLifetime;
        if (rol.enable() && rol.mode() == RotationOverLifetime.Mode.ABSOLUTE_ANGLE
                && rol.spinsOwnAxes(config.renderer.renderMode())) {
            rotation.add(rol.getRotationDegrees(t, p.mem).mul(toRad));
        }
        if (config.rotationBySpeed.enable() && config.rotationBySpeed.mode() == RotationOverLifetime.Mode.ABSOLUTE_ANGLE) {
            rotation.add(config.rotationBySpeed.getRotationDegrees(p.speedBlocksPerSecond(), p.mem).mul(toRad));
        }
        if (config.noise.isLegacy()) {
            rotation.add(config.noise.getRotationDegrees(t, p.mem));
        }
        p.currentRotationRad.set(rotation);
    }

    // Photon's integrateRotation: one step of the angular-velocity modes (degrees per second, a tick is 0.05 s)
    static void integrateRotation(ParticleEmitterConfig config, ParticleState p, double t, float dt) {
        p.accumOuterRotPrevRad.set(p.accumOuterRotRad);
        if (!(dt > 0f)) {
            return;
        }
        float toRadPerStep = (float) (Math.PI / 180.0) * dt * 0.05f;
        RotationOverLifetime rol = config.rotationOverLifetime;
        if (rol.enable() && rol.mode() == RotationOverLifetime.Mode.ANGULAR_VELOCITY) {
            Vec3 delta = rol.getRotationDegrees(t, p.mem).mul(toRadPerStep);
            if (rol.spinsOwnAxes(config.renderer.renderMode())) {
                p.accumRotRad.add(delta);
            } else {
                p.accumOuterRotRad.add(delta);
            }
        }
        RotationBySpeed rbs = config.rotationBySpeed;
        if (rbs.enable() && rbs.mode() == RotationOverLifetime.Mode.ANGULAR_VELOCITY) {
            p.accumRotRad.add(rbs.getRotationDegrees(p.speedBlocksPerSecond(), p.mem).mul(toRadPerStep));
        }
        if (config.noise.isField()) {
            // the field's z rolls the particle; the curves are read mid-step
            p.accumRotRad.z += config.noise.fieldAngularVelocity(p.tAt(-dt * 0.5f), p.mem, p.noiseField.z) * dt * 0.05f;
        }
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
