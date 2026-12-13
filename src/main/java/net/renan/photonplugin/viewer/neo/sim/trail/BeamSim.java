package net.renan.photonplugin.viewer.neo.sim.trail;

import net.renan.photonplugin.viewer.common.math.ColorMath;
import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.common.model.UvRect;
import net.renan.photonplugin.viewer.neo.model.object.BeamConfig;
import net.renan.photonplugin.viewer.neo.model.scene.Transform;
import net.renan.photonplugin.viewer.neo.sim.ConfigOverrides;
import net.renan.photonplugin.viewer.neo.sim.MemRandom;
import net.renan.photonplugin.viewer.neo.sim.SceneNode;

import java.util.Random;

public final class BeamSim {
    private final BeamConfig authored;
    private final java.util.Map<String, Object> overrides = new java.util.HashMap<>();
    private final Transform sceneTransform;
    private final MemRandom mem;
    private BeamConfig config;
    private float age;
    // Normalized age at the end of the last tick (Photon's Emitter.t); drawing advances it by partial / duration.
    private double t;
    // Beam color computed at the last tick and at the one before it. Like in Photon it is sampled with the t of the
    // previous tick (the beam updates before its emitter ages), and drawing interpolates the two by partial.
    private int color;
    private int colorOrigin;

    private int delay;
    private boolean removed;
    private SceneNode node;
    // Where the preview moves the far end of the beam (PreviewMotion BEAM_ENDS), in world space; null when it does not
    private Vec3 previewEndOffset;

    public BeamSim(BeamConfig config, Transform sceneTransform, Random random) {
        this.config = config;
        this.sceneTransform = sceneTransform;
        this.mem = new MemRandom(random);
        this.authored = config;
        this.delay = config.startDelay;
        this.color = sampleColor(0);
        this.colorOrigin = color;
    }

    public SceneNode node() {
        return node;
    }

    public void setNode(SceneNode node) {
        this.node = node;
    }

    public void tick(float dt) {
        if (removed) {
            return;
        }
        colorOrigin = color;
        if (delay > 0) {
            delay--;
        } else {
            color = sampleColor(tickT());
        }
        if (delay > 0) {
            age = 0;
        }
        age += dt;
        if (config.duration > 0) {
            t = config.looping ? (age % config.duration) / config.duration : Math.min(age / config.duration, 1.0);
        }
        if (!config.looping && age >= config.duration) {
            removed = true;
        }
    }

    // Winds the beam down (Photon's non-forced remove): it ends at once.
    public void windDown() {
        removed = true;
    }

    public boolean isFinishedForGood() {
        return removed;
    }

    public boolean isVisible() {
        return delay <= 0 && !removed && (node == null || node.isVisible());
    }

    // The scrolling texture window at the drawn instant.
    public UvRect uv(float partial) {
        double at = tAt(partial);
        UvRect base = config.uvAnimation != null && config.uvAnimation.enable()
                ? config.uvAnimation.getUvs(at, mem) : UvRect.FULL;
        float offset = -(float) config.emitRate.get(at, mem.of("beam-emit"));
        return new UvRect(base.u0() + offset, base.v0(), base.u1() + offset, base.v1());
    }

    public void setOverride(String path, Object value) {
        if (!java.util.Objects.equals(overrides.put(path, value), value)) {
            config = ConfigOverrides.apply(authored, overrides);
        }
    }

    public BeamConfig config() {
        return config;
    }

    public Vec3 from() {
        return sceneTransform.position().copy();
    }

    public void setPreviewEndOffset(Vec3 offset) {
        previewEndOffset = offset == null ? null : offset.copy();
    }

    public Vec3 to() {
        Vec3 end = sceneTransform.transformPoint(config.end);
        return previewEndOffset == null ? end : end.add(previewEndOffset);
    }

    public float width(float partial) {
        return (float) config.width.get(tAt(partial), mem.of("beam-width"));
    }

    public int color(float partial) {
        return colorOrigin == color ? color : ColorMath.blendArgb(colorOrigin, color, partial);
    }

    private int sampleColor(double at) {
        return (int) Math.round(config.color.get(at, mem.of("beam-color")));
    }

    // Light levels {block, sky} at the fraction of the tick being drawn (Photon's getRealLight(partial)). Without
    // "Fixed Light" the beam is as bright as the editor world: full bright.
    public int[] light(float partial) {
        if (!config.lights.enable()) {
            return new int[]{15, 15};
        }
        double at = tAt(partial);
        return new int[]{Math.clamp(config.lights.getBlockLight(at, mem), 0, 15),
                Math.clamp(config.lights.getSkyLight(at, mem), 0, 15)};
    }

    // t as the beam sees it during a tick: 0 while it waits for its delay.
    private double tickT() {
        return delay > 0 ? 0 : t;
    }

    // Photon's Emitter.getT(partialTicks): the last tick's t advanced by partial / duration, clamped unless looping.
    private double tAt(float partial) {
        if (delay > 0 || config.duration <= 0) {
            return 0;
        }
        double at = t + partial / (double) config.duration;
        return config.looping ? at : Math.max(0.0, Math.min(at, 1.0));
    }
}
