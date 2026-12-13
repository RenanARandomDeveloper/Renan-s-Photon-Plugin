package net.renan.photonplugin.viewer.neo.sim.particle;

import net.renan.photonplugin.viewer.common.math.ColorMath;
import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.common.render.SceneLighting;
import net.renan.photonplugin.viewer.neo.model.object.ParticleEmitterConfig;
import net.renan.photonplugin.viewer.neo.model.setting.LightEmission;
import net.renan.photonplugin.viewer.neo.sim.SceneNode;

import java.util.List;

// Turns an emitter's particles into lights for the scene lighting. Only a share of them (the ratio) gets a light, and
// at most maxLights per emitter; which ones is remembered per particle, so the same particles keep their light.
// Intensity, range and color are sampled over the particle's life.
final class ParticleLights {
    private final ParticleEmitterSim emitter;
    private final Object lightPickKey = new Object();
    private final Object lightColorKey = new Object();
    private final Object lightIntensityKey = new Object();
    private final Object lightRangeKey = new Object();
    private final Object lightVolumetricKey = new Object();

    ParticleLights(ParticleEmitterSim emitter) {
        this.emitter = emitter;
    }

    void submit(List<SceneLighting.Light> out) {
        ParticleEmitterConfig config = emitter.config();
        SceneNode node = emitter.node();
        List<ParticleState> particles = emitter.particles();
        LightEmission le = config.lightEmission;
        if (le == null || !le.enable() || !node.isActive() || !node.isVisible()) {
            return;
        }
        int budget = le.maxLights();
        float[] rgba = new float[4];
        for (ParticleState p : particles) {
            if (budget <= 0) {
                return;
            }
            if (p.delay > 0 || p.removed || p.mem.get(lightPickKey) > le.ratio()) {
                continue;
            }
            float t = p.t();
            float intensity = (float) le.intensity().get(t, p.mem.of(lightIntensityKey));
            float range = (float) le.range().get(t, p.mem.of(lightRangeKey));
            float alpha = ColorMath.alpha(p.currentColor) / 255f;
            if (le.alphaAffectsIntensity()) {
                intensity *= alpha;
            }
            if (le.sizeAffectsRange()) {
                range *= p.maxSizeComponent();
            }
            if (intensity <= 0 || range <= 0) {
                continue;
            }
            le.color().sampleRgba(t, p.mem.of(lightColorKey), rgba);
            float r = rgba[0], g = rgba[1], b = rgba[2];
            if (le.useParticleColor()) {
                r *= ColorMath.red(p.currentColor) / 255f;
                g *= ColorMath.green(p.currentColor) / 255f;
                b *= ColorMath.blue(p.currentColor) / 255f;
            }
            boolean spot = le.spot().enable();
            Vec3 axis = new Vec3(0, -1, 0);
            if (spot) {
                axis = lightSpotAxis(p, le.spot());
            }
            float volumetric = 0f;
            if (le.volumetricEnable()) {
                volumetric = Math.max(0f, (float) le.volumetricStrength().get(t, p.mem.of(lightVolumetricKey)));
            }
            out.add(SceneLighting.Light.of(new Vec3(p.position), r * intensity, g * intensity, b * intensity, range,
                    spot, axis, le.spot().innerAngle(), le.spot().outerAngle(), volumetric));
            budget--;
        }
    }

    // A spot points where the particle moves (align to velocity) or along its direction in the chosen space; it points
    // down when there is nothing to go by.
    private Vec3 lightSpotAxis(ParticleState p, LightEmission.Spot spot) {
        if (spot.alignToVelocity() && p.velocity.lengthSquared() > 1e-8f) {
            return new Vec3(p.velocity).normalize();
        }
        Vec3 dir = new Vec3(spot.direction());
        switch (spot.space()) {
            case LOCAL -> dir = emitter.simDirToWorld(ParticleMotion.emitterDirToSim(p, dir));
            case CUSTOM -> {
                SceneNode custom = emitter.customNode(spot.customSpaceId());
                if (custom != null) {
                    dir = custom.localToWorld().transformDirection(dir);
                }
            }
            default -> {
            }
        }
        return dir.lengthSquared() > 1e-12f ? dir.normalize() : new Vec3(0, -1, 0);
    }
}
