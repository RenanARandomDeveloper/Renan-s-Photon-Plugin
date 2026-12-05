package net.renan.photonplugin.viewer.forge.particle;

import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.forge.config.ForgeConfig;
import net.renan.photonplugin.viewer.forge.object.FParticleEmitter;
import net.renan.photonplugin.viewer.forge.support.FUtil;

final class FTileVelocity {
    private FTileVelocity() {
    }

    private static Vec3 rotateAbout(Vec3 v, int axis, float angle) {
        Vec3 copy = v.copy();
        return switch (axis) {
            case 0 -> FUtil.rotateX(copy, angle);
            case 1 -> FUtil.rotateY(copy, angle);
            default -> FUtil.rotateZ(copy, angle);
        };
    }

    static Vec3 getInternalVelocity(FTile tile) {
        ForgeConfig.ParticleCfg config = tile.config;
        Vec3 velocity = new Vec3(tile.velocityX, tile.velocityY, tile.velocityZ);
        if (config.velocityOverLifetime.enable) {
            velocity.add(velocityAddition(tile));
        }
        if (config.forceOverLifetime.enable && config.forceOverLifetime.simulationSpace == ForgeConfig.Space.Local) {
            velocity.add(force(tile));
        }
        return velocity;
    }

    static Vec3 getRealVelocity(FTile tile) {
        ForgeConfig.ParticleCfg config = tile.config;
        FParticleEmitter emitter = tile.emitter;
        Vec3 velocity = tile.spaceTransform().transformDirection(getInternalVelocity(tile));
        if (config.forceOverLifetime.enable && config.forceOverLifetime.simulationSpace == ForgeConfig.Space.World) {
            velocity.add(force(tile));
        }
        if (config.inheritVelocity.enable && config.inheritVelocity.mode == ForgeConfig.InheritMode.CURRENT) {
            velocity.add(emitter.velocity);
        }
        if (config.velocityOverLifetime.enable) {
            float multiplier = (float) config.velocityOverLifetime.speedModifier.get(tile.t,
                    () -> tile.getMemRandom(config.velocityOverLifetime));
            velocity.mul(multiplier);
        }
        return velocity;
    }

    private static Vec3 force(FTile tile) {
        ForgeConfig.ParticleCfg config = tile.config;
        ForgeConfig.ForceOverLifetimeCfg c = config.forceOverLifetime;
        return c.force.get(tile.t, () -> tile.getMemRandom(c)).mul(0.05f);
    }

    private static Vec3 velocityAddition(FTile tile) {
        ForgeConfig.ParticleCfg config = tile.config;
        ForgeConfig.VelocityOverLifetimeCfg c = config.velocityOverLifetime;
        float lifetimeT = tile.t;
        Vec3 addition = c.linear.get(lifetimeT, () -> tile.getMemRandom("vol0")).mul(0.05f);
        Vec3 orbital = c.orbital.get(lifetimeT, () -> tile.getMemRandom("vol1"));
        Vec3 center = c.offset.get(lifetimeT, () -> tile.getMemRandom("vol2"));
        if (orbital.x == 0 && orbital.y == 0 && orbital.z == 0) {
            return addition;
        }
        Vec3[] axes = {new Vec3(1, 0, 0), new Vec3(0, 1, 0), new Vec3(0, 0, 1)};
        float[] speeds = {orbital.x, orbital.y, orbital.z};
        switch (c.orbitalMode) {
            case AngularVelocity -> {
                Vec3 toPoint = tile.getLocalPos(0).sub(center);
                for (int i = 0; i < 3; i++) {
                    if (speeds[i] != 0) {
                        Vec3 radius = toPoint.copy().sub(FUtil.project(toPoint.copy(), axes[i]));
                        addition.add(rotateAbout(radius, i, speeds[i] * 0.05f).sub(radius));
                    }
                }
            }
            case LinearVelocity -> {
                Vec3 toPoint = tile.getLocalPos(0).sub(center);
                for (int i = 0; i < 3; i++) {
                    if (speeds[i] != 0) {
                        Vec3 radius = toPoint.copy().sub(FUtil.project(toPoint.copy(), axes[i]));
                        float length = radius.length();
                        if (length > 1e-8f) {
                            addition.add(rotateAbout(radius, i, speeds[i] * 0.05f / length).sub(radius));
                        }
                    }
                }
            }
            case FixedVelocity -> {
                Vec3 toCenter = center.sub(tile.getLocalPos(0));
                for (int i = 0; i < 3; i++) {
                    if (speeds[i] != 0) {
                        addition.add(toCenter.copy().cross(axes[i]).normalize().mul(speeds[i] * 0.05f));
                    }
                }
            }
        }
        return addition;
    }
}
