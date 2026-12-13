package net.renan.photonplugin.viewer.forge.particle;

import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.forge.config.ForgeConfig;
import net.renan.photonplugin.viewer.forge.config.ForgeConfig.NoiseCfg;
import net.renan.photonplugin.viewer.forge.object.FParticleEmitter;
import net.renan.photonplugin.viewer.forge.support.FUtil;

final class FTileModules {
    private FTileModules() {
    }

    // Speeds are multiplied by 20 (ticks per second) before they are compared with the speed range.
    static void updateSize(FTile tile) {
        ForgeConfig.ParticleCfg config = tile.config;
        if (config.sizeBySpeed.enable || config.sizeOverLifetime.enable || config.noise.enable) {
            Vec3 size = tile.initialSize.copy();
            Vec3 mul = new Vec3(1, 1, 1);
            if (config.noise.enable) {
                size.add(noiseSize(tile, 0));
            }
            if (config.sizeBySpeed.enable) {
                ForgeConfig.SizeBySpeedCfg c = config.sizeBySpeed;
                float value = tile.getRealVelocity().length() * 20;
                float st = (value - c.speedRange.a) / (c.speedRange.b - c.speedRange.a);
                mul.mul(c.size.get(FTile.safe(st), () -> tile.getMemRandom("sbs0")));
            }
            if (config.sizeOverLifetime.enable) {
                mul.mul(config.sizeOverLifetime.size.get(tile.getT(0), () -> tile.getMemRandom("sol0")));
            }
            tile.setSize(size.mul(mul));
        }
    }

    static void updateRotation(FTile tile) {
        ForgeConfig.ParticleCfg config = tile.config;
        if (config.rotationOverLifetime.enable || config.rotationBySpeed.enable || config.noise.enable) {
            Vec3 rotation = tile.initialRotation.copy();
            if (config.rotationOverLifetime.enable) {
                ForgeConfig.RotationOverLifetimeCfg c = config.rotationOverLifetime;
                float rt = tile.getT(0);
                rotation.add(new Vec3((float) c.yaw.get(rt, () -> tile.getMemRandom("rol2")),
                        (float) c.pitch.get(rt, () -> tile.getMemRandom("rol1")),
                        (float) c.roll.get(rt, () -> tile.getMemRandom("rol0"))).mul(FUtil.TWO_PI / 360));
            }
            if (config.rotationBySpeed.enable) {
                ForgeConfig.RotationBySpeedCfg c = config.rotationBySpeed;
                float value = tile.getRealVelocity().length() * 20;
                float st = FTile.safe((value - c.speedRange.a) / (c.speedRange.b - c.speedRange.a));
                rotation.add(new Vec3((float) c.roll.get(st, () -> tile.getMemRandom("rbs0")),
                        (float) c.pitch.get(st, () -> tile.getMemRandom("rbs1")),
                        (float) c.yaw.get(st, () -> tile.getMemRandom("rbs2"))).mul(FUtil.TWO_PI / 360));
            }
            if (config.noise.enable) {
                rotation.add(noiseRotation(tile, 0));
            }
            tile.setRotation(rotation);
        }
    }

    static void updateColor(FTile tile) {
        ForgeConfig.ParticleCfg config = tile.config;
        if (config.colorOverLifetime.enable || config.colorBySpeed.enable) {
            float[] color = tile.initialColor.clone();
            if (config.colorOverLifetime.enable) {
                ForgeConfig.ColorOverLifetimeCfg c = config.colorOverLifetime;
                int packed = (int) c.color.get(tile.getT(0), () -> tile.getMemRandom(c));
                color[0] *= FUtil.red(packed);
                color[1] *= FUtil.green(packed);
                color[2] *= FUtil.blue(packed);
                color[3] *= FUtil.alpha(packed);
            }
            if (config.colorBySpeed.enable) {
                ForgeConfig.ColorBySpeedCfg c = config.colorBySpeed;
                float value = tile.getRealVelocity().length() * 20;
                float st = FTile.safe((value - c.speedRange.a) / (c.speedRange.b - c.speedRange.a));
                int packed = (int) c.color.get(st, () -> tile.getMemRandom(c));
                color[0] *= FUtil.red(packed);
                color[1] *= FUtil.green(packed);
                color[2] *= FUtil.blue(packed);
                color[3] *= FUtil.alpha(packed);
            }
            tile.setColor(color);
        }
    }

    // Particles are fully lit, unless the light module or bloom takes care of it.
    static void updateLight(FTile tile) {
        ForgeConfig.ParticleCfg config = tile.config;
        if (config.lights.enable || config.renderer.bloomEffect) {
            return;
        }

        tile.light = FUtil.FULL_BRIGHT;
    }

    // Each particle has its own noise seed (see setupSeed). The remap curve is evaluated over the noise taken from
    // -1..1 to 0..1.
    private static float noise(FTile tile, float t) {
        ForgeConfig.ParticleCfg config = tile.config;
        FParticleEmitter emitter = tile.emitter;
        NoiseCfg n = config.noise;
        double input = t * n.frequency;
        float value = (float) switch (n.quality) {
            case Noise1D -> emitter.noiseGen.noise(input);
            case Noise2D -> emitter.noiseGen.noise(input, input);
            case Noise3D -> emitter.noiseGen.noise(input, input, input);
        };
        if (n.remapEnable && n.remapCurve != null) {
            value = (float) n.remapCurve.get((value + 1) / 2, () -> 0f);
        }
        return value;
    }

    private static void setupSeed(FTile tile) {
        FParticleEmitter emitter = tile.emitter;
        emitter.noiseGen.setSeed(tile.getMemRandom("noise-seed", rnd -> (float) rnd.nextGaussian()) * 255);
    }

    static Vec3 noiseRotation(FTile tile, float partial) {
        ForgeConfig.ParticleCfg config = tile.config;
        setupSeed(tile);
        float t = tile.getT(partial);
        float degree = (float) config.noise.rotation.get(t, () -> tile.getMemRandom("noise-rotation"));
        if (degree != 0) {
            return new Vec3(degree, 0, 0).mul(noise(tile, (t + 10 * tile.getMemRandom("noise-rotation-degree")) * 100)
                    * FUtil.TWO_PI / 360);
        }
        return new Vec3(0, 0, 0);
    }

    static Vec3 noiseSize(FTile tile, float partial) {
        ForgeConfig.ParticleCfg config = tile.config;
        setupSeed(tile);
        float t = tile.getT(partial);
        float scale = (float) config.noise.size.get(t, () -> tile.getMemRandom("noise-size"));
        if (scale != 0) {
            return new Vec3(scale, scale, scale).mul(noise(tile, (t + 10 * tile.getMemRandom("noise-size-scale")) * 100));
        }
        return new Vec3(0, 0, 0);
    }

    static Vec3 noisePosition(FTile tile, float partial) {
        ForgeConfig.ParticleCfg config = tile.config;
        setupSeed(tile);
        float t = tile.getT(partial);
        Vec3 offset = config.noise.position.get(t, () -> tile.getMemRandom("noise-position"));
        if (!(offset.x == 0 && offset.y == 0 && offset.z == 0)) {
            offset.mul(noise(tile, (t + 10 * tile.getMemRandom("noise-position-x")) * 100),
                    noise(tile, (t + 10 * tile.getMemRandom("noise-position-y")) * 100),
                    noise(tile, (t + 10 * tile.getMemRandom("noise-position-z")) * 100));
            return offset;
        }
        return new Vec3(0, 0, 0);
    }
}
