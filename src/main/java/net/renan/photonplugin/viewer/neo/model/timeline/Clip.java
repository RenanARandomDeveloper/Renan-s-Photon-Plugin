package net.renan.photonplugin.viewer.neo.model.timeline;

// A stretch of a track. For control clips, drain makes leaving the clip wind the object down instead of cutting it, and
// restartOnSeam makes the clip restart its object whenever the timeline wraps or jumps while the clip stays on (the
// default only restarts an object that has finished).
public record Clip(double start, double duration, float speed, String targetId, long seed, boolean randomSeed,
                   boolean drain, boolean restartOnSeam) {
    public double end() {
        return start + duration;
    }

    public boolean contains(double time) {
        return time >= start && time < end();
    }
}
