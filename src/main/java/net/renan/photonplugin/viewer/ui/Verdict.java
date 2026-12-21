package net.renan.photonplugin.viewer.ui;

// What the session knows about Chromium as a renderer: nothing yet (the check is still running or has not started), that
// it works, or that it does not and why. The reason is shown in the log as the reason for using the CPU renderer.
sealed interface Verdict {
    Verdict PENDING = new Pending();
    Verdict USABLE = new Usable();

    record Pending() implements Verdict {
    }

    record Usable() implements Verdict {
    }

    record Unusable(String reason) implements Verdict {
    }
}
