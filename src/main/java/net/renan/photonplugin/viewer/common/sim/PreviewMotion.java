package net.renan.photonplugin.viewer.common.sim;

import net.renan.photonplugin.viewer.common.math.Vec3;

import java.util.function.Function;

// A path the preview gives the effect so that what needs movement to show (trails, ribbons, beams that follow a target)
// shows without anyone moving it: the effect (or only its beam ends) goes round a circle, along a figure eight or
// back and forth along a line, around where it was authored. Off by default; the preview only plays it, nothing of
// it is saved with the effect.
public record PreviewMotion(Mode mode, Target target, float radius, float periodSeconds) {
    public static final PreviewMotion NONE = new PreviewMotion(Mode.NONE, Target.EFFECT, 2f, 3f);
    private static final float SECONDS_PER_TICK = 0.05f;

    public PreviewMotion {
        mode = mode == null ? Mode.NONE : mode;
        target = target == null ? Target.EFFECT : target;
        radius = Float.isFinite(radius) ? Math.max(0f, radius) : 2f;
        periodSeconds = Float.isFinite(periodSeconds) && periodSeconds > 0.05f ? periodSeconds : 3f;
    }

    public static PreviewMotion circle(float radius, float periodSeconds) {
        return new PreviewMotion(Mode.CIRCLE, Target.EFFECT, radius, periodSeconds);
    }

    public static PreviewMotion eight(float radius, float periodSeconds) {
        return new PreviewMotion(Mode.EIGHT, Target.EFFECT, radius, periodSeconds);
    }

    public static PreviewMotion line(float radius, float periodSeconds) {
        return new PreviewMotion(Mode.LINE, Target.EFFECT, radius, periodSeconds);
    }

    // From system properties (or any lookup): photon.preview.motion = circle | line | eight | none, .radius (blocks),
    // .period (seconds), .target = effect | beam-ends. Anything unreadable leaves the motion off.
    public static PreviewMotion fromProperties(Function<String, String> lookup) {
        try {
            String mode = lookup.apply("photon.preview.motion");
            if (mode == null) {
                return NONE;
            }
            Mode parsed = switch (mode.trim().toLowerCase(java.util.Locale.ROOT)) {
                case "circle" -> Mode.CIRCLE;
                case "line" -> Mode.LINE;
                case "eight" -> Mode.EIGHT;
                default -> Mode.NONE;
            };
            String radius = lookup.apply("photon.preview.motion.radius");
            String period = lookup.apply("photon.preview.motion.period");
            String target = lookup.apply("photon.preview.motion.target");
            return new PreviewMotion(parsed,
                    target != null && target.trim().equalsIgnoreCase("beam-ends") ? Target.BEAM_ENDS : Target.EFFECT,
                    radius == null ? 2f : Float.parseFloat(radius.trim()),
                    period == null ? 3f : Float.parseFloat(period.trim()));
        } catch (RuntimeException e) {
            return NONE;
        }
    }

    public boolean active() {
        return mode != Mode.NONE && radius > 0f;
    }

    public PreviewMotion movingBeamEnds() {
        return new PreviewMotion(mode, Target.BEAM_ENDS, radius, periodSeconds);
    }

    // Where the path is after `ticks` of effect time, relative to the authored position: a circle of `radius` on the
    // ground plane, a figure eight of half-width `radius`,
    // or a line of half-length `radius` along X. At time 0 the circle is at (radius, 0, 0).
    public Vec3 offsetAt(float ticks) {
        if (!active()) {
            return new Vec3(0, 0, 0);
        }
        double phase = 2.0 * Math.PI * (ticks * SECONDS_PER_TICK) / periodSeconds;
        return switch (mode) {
            case CIRCLE -> new Vec3((float) (radius * Math.cos(phase)), 0f, (float) (radius * Math.sin(phase)));
            case LINE -> new Vec3((float) (radius * Math.sin(phase)), 0f, 0f);
            case EIGHT ->
                    new Vec3((float) (radius * Math.sin(phase)), 0f, (float) (radius * 0.5 * Math.sin(2.0 * phase)));
            default -> new Vec3(0, 0, 0);
        };
    }

    public enum Mode {NONE, CIRCLE, LINE, EIGHT}

    // EFFECT: the whole effect moves. BEAM_ENDS: the effect stays and the far end of each beam follows the path.
    public enum Target {EFFECT, BEAM_ENDS}
}
