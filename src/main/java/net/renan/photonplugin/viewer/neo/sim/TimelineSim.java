package net.renan.photonplugin.viewer.neo.sim;

import net.renan.photonplugin.viewer.common.math.Quat;
import net.renan.photonplugin.viewer.neo.model.timeline.AnimatedProperty;
import net.renan.photonplugin.viewer.neo.model.timeline.Clip;
import net.renan.photonplugin.viewer.neo.model.timeline.Timeline;
import net.renan.photonplugin.viewer.neo.model.timeline.Track;

import java.util.*;
import java.util.function.Predicate;

final class TimelineSim {
    private static final float DEG_TO_RAD = (float) Math.toRadians(1);

    private final FxSceneSimulation scene;
    private final Timeline timeline;
    private final InstanceSim owner;
    private final Map<String, Clip> lastControlClip = new HashMap<>();
    // Objects whose control clip ended in a drain: they stay alive while what they show finishes.
    private final Set<String> draining = new HashSet<>();
    private final Map<String, Set<String>> lastAnimated = new HashMap<>();
    private Set<String> lastControlled = new HashSet<>();
    private Set<String> lastSpeedControlled = new HashSet<>();
    private double duration;
    private SectionClock clock;
    // The time of the last evaluation: a frame samples between it and the next tick.
    private double lastEvalTime;
    // Set once the effect was stopped for good: the timeline freezes where it is and counts as finished.
    private boolean stopped;

    TimelineSim(FxSceneSimulation scene, Timeline timeline) {
        this(scene, timeline, null);
    }

    TimelineSim(FxSceneSimulation scene, Timeline timeline, InstanceSim owner) {
        this.scene = scene;
        this.timeline = timeline;
        this.owner = owner;
        this.duration = timeline.duration();
    }

    private static Set<String> controlledIds(List<Track> leaves) {
        Set<String> ids = new HashSet<>();
        for (Track track : leaves) {
            if (track.kind == Track.Kind.ACTIVATOR) {
                if (track.targetId != null) {
                    ids.add(track.targetId);
                }
            } else if (track.kind == Track.Kind.CONTROL) {
                for (Clip clip : track.clips) {
                    if (clip.targetId() != null) {
                        ids.add(clip.targetId());
                    }
                }
            }
        }
        return ids;
    }

    private static String propertyKey(AnimatedProperty property) {
        return switch (property.kind) {
            case POSITION -> "transform.position";
            case ROTATION -> "transform.rotation";
            case SCALE -> "transform.scale";
            case CONFIG -> "config:" + property.path;
            case SPEED -> null;
        };
    }

    boolean isEmpty() {
        return timeline.isEmpty();
    }

    // No future content: the timeline is empty, its clock ran into an end section, or it passed the content end.
    boolean isFinished() {
        return timeline.isEmpty() || stopped || clock != null && (clock.ended() || clock.time() > duration);
    }

    void begin() {
        duration = timeline.duration();
        clock = new SectionClock(timeline.sections, duration, timeline.releaseSection, timeline.releaseNow);
        stopped = false;
        lastControlClip.clear();
        lastControlled = new HashSet<>();
        lastSpeedControlled = new HashSet<>();
        lastAnimated.clear();
        draining.clear();
        evaluate(clock.time(), true);
    }

    // Evaluates the timeline at the clock's time and only then advances it (a negative rate does not go backward). After
    // an end section the evaluation is "nothing on": what was on stops, or drains.
    void tick(float rate) {
        if (stopped) {
            return;
        }
        clock.applyPendingJump();
        boolean ending = clock.endPending();
        evaluate(clock.time(), !ending && !clock.ended());
        if (ending) {
            clock.markEnded();
        }
        clock.step(Math.max(0f, rate));
    }

    // The effect is being stopped: plays the release chain out. False (nothing changes) without a release section or
    // when the timeline is no longer running.
    boolean beginWindDown() {
        return clock != null && !stopped && !isFinished() && clock.beginWindDown();
    }

    // The effect was stopped for good: the timeline freezes and counts as finished.
    void stop() {
        stopped = true;
    }

    // Per-frame pass: samples the animation tracks again at the fraction of the tick being drawn (Photon's
    // TimelinePlayer.frame), never past a section seam that does not run on.
    void frame(float partial) {
        if (clock == null || clock.ended() || stopped) {
            return;
        }
        applyAnimations(timeline.leafTracks(), Math.min(lastEvalTime + partial, clock.frameCap()));
    }

    // Applies the timeline at the given instant: releases objects that are no longer controlled; for each controlled
    // one, decides whether it is alive (tick) and visible (render) from the activator and control tracks, restarting
    // the object when the control clip changes; then applies animations and speeds and starts instances that became
    // active. In an instance, ids controlled by an outer timeline are left to it.
    private void evaluate(double time, boolean live) {
        lastEvalTime = time;
        boolean jumped = clock.consumeJumped();
        List<Track> leaves = timeline.leafTracks();
        Set<String> controlled = controlledIds(leaves);
        if (owner != null) {
            controlled.removeIf(id -> !owns(id) && drivenAbove(outer -> outer.gates(id)));
        }
        for (String id : lastControlled) {
            if (!controlled.contains(id)) {
                SceneNode node = scene.node(id);
                if (node != null) {
                    release(node);
                    lastControlClip.remove(id);
                    draining.remove(id);
                }
            }
        }
        lastControlled = controlled;
        // A restart resets the whole subtree (gates included), so every restart of the pass comes before any gate is
        // set: gated first, a child would be switched back on for a tick by its parent's control clip restarting it
        // (Photon TimelinePlayer).
        List<SceneNode> gatedNodes = new ArrayList<>();
        List<boolean[]> gateStates = new ArrayList<>();
        for (String id : controlled) {
            SceneNode node = scene.node(id);
            if (node == null) {
                continue;
            }
            boolean hasActivator = false;
            boolean activatorActive = false;
            boolean hasControl = false;
            Clip controlClip = null;
            for (Track track : leaves) {
                if (track.kind == Track.Kind.ACTIVATOR) {
                    if (id.equals(track.targetId)) {
                        hasActivator = true;
                        if (live && track.clipAt(time) != null) {
                            activatorActive = true;
                        }
                    }
                } else if (track.kind == Track.Kind.CONTROL) {
                    for (Clip clip : track.clips) {
                        if (id.equals(clip.targetId())) {
                            hasControl = true;
                            break;
                        }
                    }
                    if (live && controlClip == null) {
                        controlClip = track.clipForObjectAt(id, time);
                    }
                }
            }
            // Entering (or switching to) a control clip restarts the object. Leaving a draining clip winds it down and
            // keeps it running meanwhile. A clip that stays on across a wrap or jump of the clock restarts the object
            // when it asks for it or when the object has finished.
            Clip previous = lastControlClip.get(id);
            // Nothing new starts under something winding down: there a clip coming on is as if it were not there.
            if (controlClip != null && controlClip != previous && scene.hasWindingDownAncestor(node)) {
                controlClip = null;
            }
            if (controlClip != previous) {
                if (controlClip != null) {
                    draining.remove(id);
                    restart(node, controlClip);
                } else if (previous != null && previous.drain()) {
                    scene.windDownSubtree(node);
                    draining.add(id);
                }
                lastControlClip.put(id, controlClip);
            } else if (jumped && controlClip != null && !scene.hasWindingDownAncestor(node)
                    && (controlClip.restartOnSeam() || !scene.isPlaying(node))) {
                restart(node, controlClip);
            }
            if (controlClip == null && draining.contains(id) && !scene.isPlaying(node)) {
                draining.remove(id);
            }
            boolean drainingNow = controlClip == null && draining.contains(id);
            boolean alive = hasControl ? controlClip != null || drainingNow : (!hasActivator || activatorActive);
            boolean visible = !hasActivator || activatorActive;
            gatedNodes.add(node);
            gateStates.add(new boolean[]{alive, alive && visible});
        }
        for (int i = 0; i < gatedNodes.size(); i++) {
            gate(gatedNodes.get(i), gateStates.get(i)[0], gateStates.get(i)[1]);
        }
        if (!live) {
            return;
        }
        applyAnimations(leaves, time);
        applySpeed(leaves, time);
        scene.beginActiveInstances();
    }

    // Samples the animated properties of each animation track, skipping those an outer timeline already drives. With
    // instances in the scene, records in lastAnimated what was animated this frame.
    private void applyAnimations(List<Track> leaves, double time) {
        boolean tracked = scene.hasInstances();
        if (tracked) {
            lastAnimated.values().forEach(Set::clear);
        }
        for (Track track : leaves) {
            if (track.kind != Track.Kind.ANIMATION || track.targetId == null) {
                continue;
            }
            SceneNode node = scene.node(track.targetId);
            if (node == null) {
                continue;
            }
            for (AnimatedProperty property : track.properties) {
                String key = propertyKey(property);
                if (key == null || !drivesProperty(track.targetId, key)) {
                    continue;
                }
                apply(node, property, (float) time);
                if (tracked) {
                    lastAnimated.computeIfAbsent(track.targetId, k -> new HashSet<>()).add(key);
                }
            }
        }
    }

    private void apply(SceneNode node, AnimatedProperty property, float time) {
        switch (property.kind) {
            case POSITION -> {
                float[] v = property.sample(time);
                node.setLocalPosition(v[0], v[1], v[2]);
            }
            case SCALE -> {
                float[] v = property.sample(time);
                node.setLocalScale(v[0], v[1], v[2]);
            }
            case ROTATION -> {
                float[] v = property.sample(time);
                node.setLocalRotation(Quat.rotationXYZ(v[0] * DEG_TO_RAD, v[1] * DEG_TO_RAD, v[2] * DEG_TO_RAD).normalize());
            }
            case CONFIG -> scene.setOverride(node, property.path, property.configValue(time));
            case SPEED -> {
            }
        }
    }

    // Applies the speed of the speed tracks; objects the track stopped controlling go back to speed 1.
    private void applySpeed(List<Track> leaves, double time) {
        Set<String> controlled = new HashSet<>();
        for (Track track : leaves) {
            if (track.kind != Track.Kind.SPEED || track.targetId == null || !drivesSpeedOf(track.targetId)) {
                continue;
            }
            SceneNode node = scene.node(track.targetId);
            if (node != null) {
                speed(node, track.sampleSpeed(time));
                controlled.add(track.targetId);
            }
        }
        for (String id : lastSpeedControlled) {
            if (!controlled.contains(id) && drivesSpeedOf(id)) {
                SceneNode node = scene.node(id);
                if (node != null) {
                    speed(node, 1f);
                }
            }
        }
        lastSpeedControlled = controlled;
    }


    // Turns the node's tick and drawing on or off. For the instance's owner node it uses the internal gate, so it does
    // not mix with the node's gate in the outer scene.
    private void gate(SceneNode node, boolean tick, boolean render) {
        if (owner != null && node == owner.node()) {
            node.setInnerGate(tick, render);
        } else {
            node.setSelfActive(tick);
            node.setSelfVisible(render);
        }
    }

    private void release(SceneNode node) {
        if (owner == null || node == owner.node() || !drivenAbove(outer -> outer.gates(node.id))) {
            gate(node, true, true);
        }
    }

    private void speed(SceneNode node, float speed) {
        if (owner != null && node == owner.node()) {
            node.setInnerTimeScale(speed);
        } else {
            node.setSelfTimeScale(speed);
        }
    }

    // Restarts the node (or, for the instance's owner node, only its children) with the clip's seed, or a new one from
    // the scene's Random when the clip asks for a random seed.
    private void restart(SceneNode node, Clip clip) {
        long seed = clip.randomSeed() ? scene.random().nextLong() : clip.seed();
        if (owner != null && node == owner.node()) {
            for (SceneNode child : new ArrayList<>(node.children())) {
                scene.resetSubtree(child, seed);
            }
        } else {
            scene.resetSubtree(node, seed);
        }
    }

    private boolean drivesSpeedOf(String id) {
        return owner == null || owns(id) || !drivenAbove(outer -> outer.speeds(id));
    }

    private boolean drivesProperty(String id, String key) {
        return owner == null || !owns(id) && !drivenAbove(outer -> outer.animates(id, key));
    }

    private boolean owns(String id) {
        return owner != null && owner.node().id.equals(id);
    }

    // Asks whether any timeline above this instance (those of the instances that contain it, up to the scene's)
    // satisfies the test.
    private boolean drivenAbove(Predicate<TimelineSim> test) {
        for (SceneNode parent = owner.node().parent(); parent != null; parent = parent.parent()) {
            InstanceSim enclosing = scene.instanceOf(parent);
            if (enclosing != null && test.test(enclosing.timeline())) {
                return true;
            }
        }
        return test.test(scene.timelineSim());
    }


    boolean gates(String id) {
        return lastControlled.contains(id);
    }

    boolean speeds(String id) {
        return lastSpeedControlled.contains(id);
    }

    boolean animates(String id, String key) {
        Set<String> keys = lastAnimated.get(id);
        return keys != null && keys.contains(key);
    }
}
