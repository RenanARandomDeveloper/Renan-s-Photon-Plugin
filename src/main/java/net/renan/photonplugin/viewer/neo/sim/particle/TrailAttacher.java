package net.renan.photonplugin.viewer.neo.sim.particle;

import net.renan.photonplugin.viewer.common.math.ColorMath;
import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.neo.model.number.NumberFunction;
import net.renan.photonplugin.viewer.neo.model.object.ParticleEmitterConfig;
import net.renan.photonplugin.viewer.neo.model.setting.TrailsOnParticle;
import net.renan.photonplugin.viewer.neo.sim.SceneNode;
import net.renan.photonplugin.viewer.neo.sim.trail.AraTrailSim;
import net.renan.photonplugin.viewer.neo.sim.trail.PartialValue;
import net.renan.photonplugin.viewer.neo.sim.trail.TrailEmitterSim;

import java.util.Random;
import java.util.function.Function;

// Attaches to the newly created particle the trail emitter(s) configured by the trails module. Trails read the
// emitter's live config, so overrides applied later still reach them.
final class TrailAttacher {
    private final ParticleEmitterSim emitter;

    TrailAttacher(ParticleEmitterSim emitter) {
        this.emitter = emitter;
    }

    private static float maxComponent(Vec3 v) {
        return v.x > v.y ? Math.max(v.x, v.z) : Math.max(v.y, v.z);
    }

    // The longest the lifetime can get over the particle's life: the window's samples are kept that long, so a
    // lifetime that grows later still finds its path. It is an analytic bound (see RetentionBound) and never shrinks
    // (a timeline writes a new function each tick)
    private java.util.function.Supplier<Float> retentionBound(ParticleState p) {
        RetentionBound.Key key = new RetentionBound.Key();
        float[] retention = {0f};
        return () -> {
            TrailsOnParticle live = emitter.config().trails;
            NumberFunction fn = live.lifetime();
            if (key.changed(fn, live.sizeAffectsLifetime() ? emitter.config() : null)) {
                float bound = RetentionBound.upperBound(fn) * p.lifetime;
                if (live.sizeAffectsLifetime()) {
                    bound *= RetentionBound.sizeUpperBound(emitter.config(), p.initialSize, maxComponent(p.sizeAt(0f)));
                }
                retention[0] = Math.max(retention[0], bound);
            }
            return retention[0];
        };
    }

    void attach(ParticleState p) {
        Random random = emitter.random();
        SceneNode node = emitter.node();
        Function<String, SceneNode> customSpaceResolver = emitter.customSpaceResolver();
        TrailsOnParticle trails = emitter.config().trails;
        if (!trails.enable()) {
            return;
        }
        if (trails.isRibbon()) {
            // a ribbon joins the live particles (see RibbonStrips); only the colour random is drawn at birth, on the tick
            p.mem.get("trails-color");
            return;
        }
        // Only a share of the particles (the ratio) gets a trail.
        if (random.nextFloat() >= trails.ratio()) {
            return;
        }
        boolean dieWithParticles = trails.dieWithParticles();

        // Photon samples the particle's size with partial 0 when the trail ages (the size at the start of the last tick)
        // and with the drawn partial for what is on screen.
        java.util.function.Supplier<Float> lifetimeTicks = () -> {
            TrailsOnParticle live = emitter.config().trails;
            float time = (float) live.lifetime().get(p.t(), p.mem.of("trails-lifetime")) * p.lifetime;
            if (live.sizeAffectsLifetime()) {
                time *= maxComponent(p.sizeAt(0f));
            }
            return time;
        };
        PartialValue<float[]> colorMultiplier = partial -> {
            float[] color = {1f, 1f, 1f, 1f};
            TrailsOnParticle live = emitter.config().trails;
            if (live.inheritParticleColor()) {
                int particleColor = p.colorAt(partial);
                color[0] *= ColorMath.red(particleColor) / 255f;
                color[1] *= ColorMath.green(particleColor) / 255f;
                color[2] *= ColorMath.blue(particleColor) / 255f;
                color[3] *= ColorMath.alpha(particleColor) / 255f;
            }
            int c = (int) Math.round(live.colorOverLifetime().get(p.tAt(partial), p.mem.of("trails-color")));
            color[0] *= ColorMath.red(c) / 255f;
            color[1] *= ColorMath.green(c) / 255f;
            color[2] *= ColorMath.blue(c) / 255f;
            color[3] *= ColorMath.alpha(c) / 255f;
            return color;
        };

        if (trails.trailType() == TrailsOnParticle.Type.TRAIL) {
            TrailEmitterSim trail = new TrailEmitterSim(trails.trailConfig(), random, p::positionAt);
            trail.setNode(node);
            trail.setDelay(p.delay + trails.trailConfig().startDelay);
            trail.setDieWhenAllTailsRemoved(!dieWithParticles);
            trail.setOnUpdate(() -> {
                if (p.removed) {
                    trail.setRemoved(true);
                }
            });
            trail.setLifetimeSupplier(lifetimeTicks);
            trail.setWindowModeSupplier(() -> emitter.config().trails.lifetimeWindow());
            trail.setMaxRetentionSupplier(retentionBound(p));
            if (!trails.worldSpace() && emitter.config().simulationSpace != ParticleEmitterConfig.SimulationSpace.WORLD) {
                // the path follows the simulation space (the emitter moving drags it along), not the world
                trail.setLocalSpace(world -> emitter.worldToSim().transformPosition(world),
                        local -> emitter.simToWorld().transformPosition(local), p::simPositionAt);
            }
            trail.setWidthMultiplier(() -> emitter.config().trails.sizeAffectsWidth() ? maxComponent(p.sizeAt(0f)) : 1f);
            trail.setColorMultiplier(colorMultiplier);
            trail.setEmitterColor(() -> emitter.colorTintArgb());
            trail.setEmitterT(partial -> emitter.getEmitterT((float) partial));
            emitter.carriedTrails().add(trail);
        } else {
            AraTrailSim trail = new AraTrailSim(trails.araConfig(), node, customSpaceResolver, random,
                    p::positionAt,
                    () -> emitter.simSpaceRotation().rotate(new Vec3(0, 1, 0)),
                    () -> emitter.simSpaceRotation().rotate(new Vec3(0, 0, -1)),
                    () -> emitter.simSpaceRotation().rotate(new Vec3(1, 0, 0)));
            trail.setDieWhenAllTailsRemoved(!dieWithParticles);
            trail.setOnUpdate(() -> {
                if (p.removed) {
                    trail.markRemoved();
                }
            });
            // Ara trails measure their lifetime in seconds.
            trail.setLifetimeSupplier(() -> lifetimeTicks.get() / 20f);
            trail.setThicknessMultiplierSupplier(partial -> emitter.config().trails.sizeAffectsWidth() ? maxComponent(p.sizeAt(partial)) : 1f);
            trail.setColorMultiplierSupplier(colorMultiplier);
            trail.setEmitterTSupplier(emitter::getEmitterT);
            trail.warmUp();
            emitter.carriedAraTrails().add(trail);
        }
    }
}
