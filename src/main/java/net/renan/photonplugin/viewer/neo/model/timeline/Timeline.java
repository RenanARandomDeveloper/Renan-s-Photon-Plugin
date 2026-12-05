package net.renan.photonplugin.viewer.neo.model.timeline;

import java.util.ArrayList;
import java.util.List;

public final class Timeline {
    public final List<Track> tracks = new ArrayList<>();
    public final List<TimelineSection> sections = new ArrayList<>();
    // The section a non-forced stop plays before everything winds down; null for none.
    public String releaseSection;
    // Whether the release jumps at once (true) or waits for the end of the pass through the current section.
    public boolean releaseNow = true;

    private static void collect(List<Track> list, List<Track> out) {
        for (Track track : list) {
            if (track.kind == Track.Kind.GROUP) {
                if (!track.mute) {
                    collect(track.children, out);
                }
            } else if (!track.mute) {
                out.add(track);
            }
        }
    }

    public boolean isEmpty() {
        return tracks.isEmpty();
    }

    public List<Track> leafTracks() {
        List<Track> out = new ArrayList<>();
        collect(tracks, out);
        return out;
    }

    public double duration() {
        double duration = 0;
        for (Track track : leafTracks()) {
            duration = Math.max(duration, track.contentEnd());
        }
        return duration;
    }
}
