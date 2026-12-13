package net.renan.photonplugin.viewer.neo.sim;

import net.renan.photonplugin.viewer.neo.model.timeline.TimelineSection;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

// The master clock of a timeline with sections, following Photon's SectionClock. At the end of a pass through a
// section (a seam) it carries on, wraps back, jumps to another section or ends. Without sections it is the plain
// clock: time += rate. Stopping the effect (beginWindDown) sends it to the release section, if there is one, and
// then lets it run out: a forever section plays once and a section already visited ends the clock. Only the
// requests nothing in the viewer makes (jump, queue and advance from game code) are left out.
final class SectionClock {
    private static final int MAX_SEAMS_PER_STEP = 64;
    private final String[] names;
    private final double[] starts;
    private final double[] ends;
    private final int[] repeats;
    private final TimelineSection.Then[] thens;
    private final int[] targets;
    private final int release;
    private final boolean releaseNow;
    private final boolean[] visited;
    private double time;
    // -1 before the first section, names.length past the last.
    private int current = -1;
    private int pass;
    private int exitTarget = -1;
    private int pendingJump = -1;
    private int pendingQueue = -1;
    private boolean releasePending;
    private boolean releaseEntered;
    private boolean windingDown;
    private boolean endPending;
    private boolean ended;
    private boolean jumped;
    private double frameCap = Double.POSITIVE_INFINITY;

    SectionClock(List<TimelineSection> sections, double duration) {
        this(sections, duration, null, true);
    }

    SectionClock(List<TimelineSection> sections, double duration, String releaseSection, boolean releaseNow) {
        List<TimelineSection> sorted = new ArrayList<>(sections);
        sorted.sort(Comparator.comparingDouble(TimelineSection::start));
        // A section ends where the next one starts: one sharing a start, or starting at the content end, is empty.
        List<TimelineSection> kept = new ArrayList<>();
        for (TimelineSection section : sorted) {
            if (kept.isEmpty() || section.start() > kept.getLast().start()) {
                kept.add(section);
            }
        }
        while (!kept.isEmpty() && kept.getLast().start() >= duration) {
            kept.removeLast();
        }
        int n = kept.size();
        names = new String[n];
        starts = new double[n];
        ends = new double[n];
        repeats = new int[n];
        thens = new TimelineSection.Then[n];
        targets = new int[n];
        for (int i = 0; i < n; i++) {
            TimelineSection section = kept.get(i);
            names[i] = section.name();
            starts[i] = Math.max(0, section.start());
            repeats[i] = section.repeat();
            thens[i] = section.then();
        }
        for (int i = 0; i < n; i++) {
            ends[i] = i + 1 < n ? starts[i + 1] : duration;
            targets[i] = thens[i] == TimelineSection.Then.GOTO ? indexOf(kept.get(i).target()) : -1;
        }
        this.release = releaseSection == null ? -1 : indexOf(releaseSection);
        this.releaseNow = releaseNow;
        this.visited = new boolean[n];
        begin();
    }

    // Starts again from time 0.
    void begin() {
        time = 0;
        current = segmentAt(0);
        pass = 0;
        pendingJump = pendingQueue = -1;
        releasePending = windingDown = endPending = ended = jumped = false;
        releaseEntered = current >= 0 && current == release;
        Arrays.fill(visited, false);
        frameCap = frameLimit();
    }

    // The effect is being stopped: release if not already, then play the release chain out (a forever section plays
    // once, and going into a section already gone through on the way out ends it). False, with nothing changed,
    // without a release section or when the timeline has already ended.
    boolean beginWindDown() {
        if (release < 0 || windingDown || ended || endPending || current >= names.length) {
            return false;
        }
        if (!isReleased()) {
            if (releaseNow) {
                pendingJump = release;
                pendingQueue = -1;
            } else {
                pendingQueue = release;
            }
            releasePending = true;
        }
        windingDown = true;
        if (current >= 0) {
            visited[current] = true;
        }
        return true;
    }

    boolean isReleased() {
        return releasePending || releaseEntered;
    }

    // Applies a requested jump, if any (start of a tick, before evaluating).
    void applyPendingJump() {
        if (pendingJump < 0) {
            return;
        }
        int to = pendingJump;
        pendingJump = -1;
        enter(to);
        time = starts[to];
        jumped = true;
    }

    // Moves on by rate ticks, handling every seam passed on the way (done after evaluating the current time).
    void step(double rate) {
        // Frames until the next tick interpolate from the time just evaluated, so they stop at this section's seam.
        frameCap = frameLimit();
        if (ended || endPending || !(rate > 0)) {
            return;
        }
        double t = time + rate;
        int seams = 0;
        while (t >= segmentEnd(current)) {
            double end = segmentEnd(current);
            if (++seams > MAX_SEAMS_PER_STEP) {
                t = current >= 0 ? starts[current] : 0;
                break;
            }
            Exit exit = decide();
            if (exit == Exit.LINEAR) {
                int next = current + 1;
                if (next >= names.length) {
                    current = names.length;
                    break;
                }
                if (windingDown && visited[next]) {
                    time = end;
                    endPending = true;
                    return;
                }
                enter(next);
            } else if (exit == Exit.WRAP) {
                double start = starts[current];
                t = start + (t - end);
                pass++;
                jumped = true;
            } else if (exit == Exit.JUMP) {
                if (windingDown && visited[exitTarget]) {
                    time = end;
                    endPending = true;
                    return;
                }
                t = starts[exitTarget] + (t - end);
                enter(exitTarget);
                jumped = true;
            } else {
                time = end;
                endPending = true;
                return;
            }
        }
        time = t;
    }

    private Exit decide() {
        if (pendingQueue >= 0) {
            exitTarget = pendingQueue;
            pendingQueue = -1;
            return Exit.JUMP;
        }
        if (current < 0) {
            return Exit.LINEAR;
        }
        if (repeatsAgain()) {
            return Exit.WRAP;
        }
        return switch (thens[current]) {
            case END -> Exit.END;
            case GOTO -> {
                exitTarget = targets[current];
                yield exitTarget >= 0 ? Exit.JUMP : Exit.LINEAR;
            }
            case LINEAR -> Exit.LINEAR;
        };
    }

    private boolean repeatsAgain() {
        int repeat = repeats[current];
        return repeat == TimelineSection.FOREVER ? !windingDown : pass + 1 < repeat;
    }

    private void enter(int section) {
        current = section;
        pass = 0;
        if (section == release) {
            releaseEntered = true;
            releasePending = false;
        }
        if (windingDown) {
            visited[section] = true;
        }
    }

    // The timeline ran into an end: the end evaluation has been done and nothing more happens.
    void markEnded() {
        endPending = false;
        ended = true;
    }

    double time() {
        return time;
    }

    // How far a frame may sample until the next tick: short of a seam that does not run on into the next section.
    double frameCap() {
        return frameCap;
    }

    private double frameLimit() {
        if (endPending || ended) {
            return time;
        }
        if (current >= names.length) {
            return Double.POSITIVE_INFINITY;
        }
        return seamBreaks() ? Math.nextDown(segmentEnd(current)) : Double.POSITIVE_INFINITY;
    }

    // Whether the coming seam wraps, jumps or ends instead of running on into the next section.
    private boolean seamBreaks() {
        if (pendingQueue >= 0) {
            return true;
        }
        if (current < 0) {
            return false;
        }
        if (repeatsAgain() || thens[current] == TimelineSection.Then.END
                || thens[current] == TimelineSection.Then.GOTO && targets[current] >= 0) {
            return true;
        }
        int next = current + 1;
        return windingDown && next < names.length && visited[next];
    }

    boolean endPending() {
        return endPending;
    }

    boolean ended() {
        return ended;
    }

    // Whether the clock jumped (or wrapped) since this was last asked.
    boolean consumeJumped() {
        boolean was = jumped;
        jumped = false;
        return was;
    }

    private int indexOf(String name) {
        if (name == null || name.isEmpty()) {
            return -1;
        }
        return Arrays.asList(names).indexOf(name);
    }

    private int segmentAt(double t) {
        int at = -1;
        for (int i = 0; i < names.length; i++) {
            if (t >= starts[i]) {
                at = i;
            }
        }
        return at == names.length - 1 && at >= 0 && t >= ends[at] ? names.length : at;
    }

    private double segmentEnd(int segment) {
        if (segment < 0) {
            return names.length > 0 ? starts[0] : Double.POSITIVE_INFINITY;
        }
        if (segment >= names.length) {
            return Double.POSITIVE_INFINITY;
        }
        return ends[segment];
    }

    private enum Exit {LINEAR, WRAP, JUMP, END}
}
