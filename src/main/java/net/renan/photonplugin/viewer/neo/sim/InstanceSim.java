package net.renan.photonplugin.viewer.neo.sim;

import net.renan.photonplugin.viewer.neo.model.timeline.Timeline;

// Plays the timeline an fx instance brings from its source effect. It only runs while the effect that contains the
// instance lets the instance node run, and at that node's time scale.
final class InstanceSim {
    private final SceneNode node;
    private final TimelineSim timeline;
    private final FxSceneSimulation scene;
    private boolean begun;
    // Playing the source's release section before what it placed winds down.
    private boolean releasing;

    InstanceSim(FxSceneSimulation scene, SceneNode node, Timeline source) {
        this.scene = scene;
        this.node = node;
        this.timeline = new TimelineSim(scene, source, this);
    }

    SceneNode node() {
        return node;
    }

    TimelineSim timeline() {
        return timeline;
    }

    boolean isOuterActive() {
        return node.isOuterActive();
    }

    boolean beginIfActive() {
        if (begun || !node.isOuterActive()) {
            return false;
        }
        beginTimeline();
        return true;
    }

    private void beginTimeline() {
        begun = true;
        if (!timeline.isEmpty()) {
            timeline.begin();
        }
    }

    void tick(float dt) {
        if (timeline.isEmpty() || !node.isOuterActive()) {
            return;
        }
        if (!begun) {
            beginTimeline();
        }
        timeline.tick(dt * node.outerTimeScale());
        if (releasing && timeline.isFinished()) {
            releasing = false;
            scene.finishRelease(this);
        }
    }

    boolean isReleasing() {
        return releasing;
    }

    // A running source timeline with a release section plays it first; true while it does (what the instance placed
    // winds down once it is over). False when the instance winds down at once.
    boolean windDown() {
        if (!releasing && begun && node.isOuterActive() && timeline.beginWindDown()) {
            releasing = true;
        }
        return releasing;
    }

    void stopTimeline() {
        timeline.stop();
    }

    void frame(float partial) {
        if (begun && !timeline.isEmpty() && node.isOuterActive()) {
            timeline.frame(partial);
        }
    }

    boolean isTimelineRunning() {
        return begun && !timeline.isEmpty() && !timeline.isFinished();
    }

    boolean isTimelinePlaying() {
        return node.isOuterActive() && isTimelineRunning();
    }

    void reset() {
        begun = false;
        releasing = false;
    }
}
