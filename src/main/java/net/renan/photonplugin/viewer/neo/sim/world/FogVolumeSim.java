package net.renan.photonplugin.viewer.neo.sim.world;

import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.common.render.SceneLighting;
import net.renan.photonplugin.viewer.neo.model.object.FogVolumeConfig;
import net.renan.photonplugin.viewer.neo.sim.ConfigOverrides;
import net.renan.photonplugin.viewer.neo.sim.SceneNode;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Random;

// Plays a fog volume: it lasts config.lifetime ticks (or loops), takes one random value at its first tick, and samples
// its density, color and emission over its life. sample() gives the lighting what it needs, or null while nothing
// shows.
public final class FogVolumeSim {
    private final FogVolumeConfig authored;
    private final SceneNode node;
    private final Random random;
    private final Map<String, Object> overrides = new HashMap<>();
    private FogVolumeConfig config;
    // A negative age means it has not started yet; its first tick starts it.
    private float age = -1;
    private float seed;
    private boolean removed;

    public FogVolumeSim(FogVolumeConfig config, SceneNode node, Random random) {
        this.authored = config;
        this.config = config;
        this.node = node;
        this.random = random;
    }

    public SceneNode node() {
        return node;
    }

    public FogVolumeConfig config() {
        return config;
    }

    public void setOverride(String path, Object value) {
        if (!Objects.equals(overrides.put(path, value), value)) {
            config = ConfigOverrides.apply(authored, overrides);
        }
    }

    public void tick(float dt) {
        if (removed) {
            return;
        }
        if (age < 0) {
            age = 0;
            seed = random.nextFloat();
        } else {
            age += dt;
        }
        if (!config.looping && age >= config.lifetime) {
            removed = true;
        }
    }

    // Winds the object down (Photon's non-forced remove): it ends at once.
    public void windDown() {
        removed = true;
    }

    public boolean isFinishedForGood() {
        return removed;
    }

    public boolean isShowing() {
        return age >= 0 && !removed && node.isActive() && node.isVisible();
    }

    public SceneLighting.Fog sample() {
        if (!isShowing()) {
            return null;
        }
        int lifetime = Math.max(1, config.lifetime);
        float time = Math.max(age, 0);
        float t = config.looping ? (time % lifetime) / lifetime : Math.min(time / lifetime, 1f);
        java.util.function.DoubleSupplier rnd = () -> (double) seed;
        float density = (float) config.density.get(t, rnd);
        if (!(density > 0)) {
            return null;
        }
        float[] color = new float[4];
        float[] emission = new float[4];
        config.color.sampleRgba(t, rnd, color);
        config.emission.sampleRgba(t, rnd, emission);
        Vec3 center = node.localToWorld().transformPosition(new Vec3());
        Vec3 scale = node.world().scale();
        Vec3 wind = new Vec3(0, 0, 0);
        float noise = 0f;
        if (config.noiseEnable) {
            noise = config.noiseStrength;
            // The noise offset follows the wind as time passes (the age is in ticks, 20 per second).
            wind = new Vec3(config.noiseWind).mul(-time / 20f);
        }
        return SceneLighting.Fog.of(config.shape == FogVolumeConfig.Shape.SPHERE, center, node.worldToLocal(),
                node.world().rotation(), scale, density, config.edgeFalloff, config.absorption, color, emission, noise,
                config.noiseScale, wind);
    }
}
