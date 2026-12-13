package net.renan.photonplugin.viewer.neo.sim.particle;

import net.renan.photonplugin.viewer.common.math.ColorMath;
import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.neo.model.setting.TrailsOnParticle;
import net.renan.photonplugin.viewer.neo.sim.trail.TrailEmitterSim;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

// Photon's Ribbon trails: instead of a trail per particle, strip k joins the live particles whose emission
// serial is k modulo the ribbon count, oldest first (keyed on the serial so a dying particle never moves the others to
// another strip). Each strip is drawn from the particles' positions at the frame being drawn; with "Attach Ribbons To
// Transform" the emitter's own position ends it.
final class RibbonStrips {
    private static final Comparator<ParticleState> OLDEST_FIRST = Comparator
            .comparingDouble((ParticleState p) -> p.age).reversed()
            .thenComparingLong(p -> Integer.toUnsignedLong(p.serial));

    private final ParticleEmitterSim emitter;
    // Photon builds the strips from an isolated, seeded owner so that making one never consumes the emitter's RNG
    private final Random isolated = new Random(0L);
    private final List<TrailEmitterSim> strips = new ArrayList<>();
    private final List<List<ParticleState>> members = new ArrayList<>();

    RibbonStrips(ParticleEmitterSim emitter) {
        this.emitter = emitter;
    }

    List<TrailEmitterSim> strips() {
        return strips;
    }

    // after every tick: who is in which strip
    void update() {
        TrailsOnParticle trails = emitter.config().trails;
        if (!trails.enable() || !trails.isRibbon()) {
            strips.clear();
            members.clear();
            return;
        }
        int count = Math.max(1, trails.ribbonCount());
        List<ParticleState> live = new ArrayList<>();
        for (ParticleState p : emitter.particles()) {
            if (!p.removed && p.delay <= 0f) {
                live.add(p);
            }
        }
        live.sort(OLDEST_FIRST);
        while (members.size() > count) {
            members.remove(members.size() - 1);
        }
        for (List<ParticleState> list : members) {
            list.clear();
        }
        int usedSlots = 0;
        for (ParticleState p : live) {
            int slot = (int) (Integer.toUnsignedLong(p.serial) % count);
            while (members.size() <= slot) {
                members.add(new ArrayList<>());
            }
            members.get(slot).add(p);
            usedSlots = Math.max(usedSlots, slot + 1);
        }
        while (strips.size() < usedSlots) {
            strips.add(newStrip(strips.size()));
        }
        while (strips.size() > usedSlots) {
            strips.remove(strips.size() - 1);
        }
    }

    private TrailEmitterSim newStrip(int slot) {
        TrailsOnParticle trails = emitter.config().trails;
        TrailEmitterSim strip = new TrailEmitterSim(trails.trailConfig(), isolated, partial -> new Vec3());
        strip.setNode(emitter.node());
        strip.setEmitterT(partial -> emitter.getEmitterT((float) partial));
        strip.setRibbonPreparer(partial -> fill(strip, slot, partial));
        return strip;
    }

    private void fill(TrailEmitterSim strip, int slot, float partial) {
        List<TrailEmitterSim.RibbonPoint> points = new ArrayList<>();
        TrailsOnParticle trails = emitter.config().trails;
        List<ParticleState> list = slot < members.size() ? members.get(slot) : List.of();
        boolean attach = trails.attachRibbonsToTransform();
        if (list.isEmpty() || (list.size() == 1 && !attach)) {
            strip.setRibbonPoints(points);
            return;
        }
        int emitterColor = emitter.colorTintArgb();
        Vec3 prev = null;
        int total = list.size() + (attach ? 1 : 0);
        for (int i = 0; i < total; i++) {
            boolean anchor = i == list.size();
            ParticleState p = list.get(anchor ? i - 1 : i);
            Vec3 pos = anchor ? emitter.node().world().position().copy() : p.positionAt(partial);
            if (!Float.isFinite(pos.x + pos.y + pos.z)) {
                continue;
            }
            if (prev != null && pos.x == prev.x && pos.y == prev.y && pos.z == prev.z) {
                if (i < total - 1) {
                    continue;
                }
                points.remove(points.size() - 1);
            }
            prev = pos;
            int base = trails.inheritParticleColor() ? p.colorAt(partial) : emitterColor;
            float[] rgba = {ColorMath.red(base) / 255f, ColorMath.green(base) / 255f, ColorMath.blue(base) / 255f,
                    ColorMath.alpha(base) / 255f};
            int c = (int) Math.round(trails.colorOverLifetime().get(p.tAt(partial), p.mem.of("trails-color")));
            rgba[0] *= ColorMath.red(c) / 255f;
            rgba[1] *= ColorMath.green(c) / 255f;
            rgba[2] *= ColorMath.blue(c) / 255f;
            rgba[3] *= ColorMath.alpha(c) / 255f;
            float size = trails.sizeAffectsWidth() ? Math.max(p.sizeAt(partial).x, Math.max(p.sizeAt(partial).y, p.sizeAt(partial).z)) : 1f;
            points.add(new TrailEmitterSim.RibbonPoint(pos, rgba, size));
        }
        strip.setRibbonPoints(points);
    }
}
