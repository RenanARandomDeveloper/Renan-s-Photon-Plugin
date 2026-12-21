package net.renan.photonplugin.viewer.ui;

import javax.swing.*;
import java.util.ArrayDeque;
import java.util.Deque;

// What a viewer does with its Chromium page while it is off screen (tab not selected, window closed and opened again):
// it keeps it for a while instead of discarding it, so that coming back finds the page up and a new one does not have
// to be started. If the viewer does not come back within the time, or if too many pages wait, the oldest is given up
// through expired, once.
//
// Only on the event thread.
final class Parking {
    static final int PARK_MILLIS = 120_000;
    // Every page is a Chromium browser with a WebGL context; waiting ones are limited so they stay a few.
    static final int MAX_PARKED = 3;
    private static final Deque<Parking> PARKED = new ArrayDeque<>();

    private final Timer timer;
    private final Runnable expired;
    private boolean parked;

    Parking(int millis, Runnable expired) {
        this.expired = expired;
        timer = new Timer(millis, e -> expire());
        timer.setRepeats(false);
    }

    // Starts the wait (nothing changes if it has started).
    void park() {
        if (parked) {
            return;
        }
        parked = true;
        timer.restart();
        PARKED.addLast(this);
        while (PARKED.size() > MAX_PARKED) {
            PARKED.peekFirst().expire();
        }
    }

    // Ends the wait because the viewer is back: true if the page was waiting, false if it was never parked or has been
    // given up.
    boolean unpark() {
        if (!parked) {
            return false;
        }
        parked = false;
        timer.stop();
        PARKED.remove(this);
        return true;
    }

    private void expire() {
        if (unpark()) {
            expired.run();
        }
    }
}
