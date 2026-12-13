package net.renan.photonplugin.viewer.common.sim;

// What the preview found out about the effect's need for movement: trails and beams only show once something moves.
// needsAction: nothing would be drawn standing still, so the preview moves the effect on its own. hasTrails/hasBeams
// tell the preview which options are worth offering (beam ends only make sense with beams).
public record PreviewMotionAdvice(boolean needsAction, boolean hasTrails, boolean hasBeams) {
    public static final PreviewMotionAdvice NONE = new PreviewMotionAdvice(false, false, false);

    // The shape picker is worth showing for any effect with a trail or a beam
    public boolean offersOptions() {
        return hasTrails || hasBeams;
    }
}
