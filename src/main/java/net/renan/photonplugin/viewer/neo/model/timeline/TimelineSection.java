package net.renan.photonplugin.viewer.neo.model.timeline;

// A named stretch of the timeline, from its start to the next section's start (or the content end for the last one). It
// plays "repeat" times (FOREVER keeps repeating) and then goes where "then" says.
public record TimelineSection(String name, double start, int repeat, Then then, String target) {
    // Repeat value that never stops repeating.
    public static final int FOREVER = 0;

    public TimelineSection {
        name = name == null ? "" : name;
        repeat = Math.max(FOREVER, repeat);
        then = then == null ? Then.LINEAR : then;
        target = target == null ? "" : target;
    }

    public enum Then {
        // Carry on into the next section.
        LINEAR,
        END,
        // Jump to the section named by target.
        GOTO
    }
}
