package net.renan.photonplugin.viewer.ui;

import net.renan.photonplugin.io.PhotonLog;
import net.renan.photonplugin.viewer.common.render.PreviewCamera;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

// Decides how viewers are rendered and logs it. The CPU renderer works on every MCreator version and is the fallback;
// from MCreator 2026.1 on Chromium is embedded, so the viewer can be rendered on the GPU, in a WebGL2 page.
//
// Whether Chromium works here (a WebGL2 page that comes up) is found out once per session by a ChromiumProbe started
// with the first viewer. Until the verdict, viewers use the CPU, which is ready right away, and switch to Chromium if
// the verdict is good: no viewer waits for, or shows, a Chromium that does not work.
//
// The renderer JVM property (PROPERTY) forces the choice: cpu never uses Chromium; chromium also accepts software WebGL
// (SwiftShader), which auto (the default) rejects for being slower than the CPU.
final class PreviewBackend {
    static final String PROPERTY = "photonplugin.preview.renderer";
    private static final String WEBVIEW = "net.mcreator.ui.chromium.WebView";
    private static final String CEF = "org.cef.CefApp";
    private static final List<Runnable> waiting = new ArrayList<>(); // only on the event thread
    private static String lastAnnouncement;
    private static String disabledBecause;
    private static boolean chromiumWorked;
    private static boolean chromiumStarted;
    private static boolean probing;
    private static Runnable endProbe = () -> {
    };

    private PreviewBackend() {
    }

    // Chromium surface when it is proven to work; otherwise null: the viewer uses the CPU, for good if Chromium does
    // not exist (reason in the log), or only until the probe in progress decides, in which case decided runs on the
    // event thread later and the caller asks again. Chromium classes are only touched after it is known they exist, so
    // old MCreator versions never load them. host: the viewer's window, where the probe runs if it has not started yet.
    static PreviewSurface openChromium(Window host, PreviewCamera camera, String message, ChromiumSurface.Failure failed,
                                       Runnable decided) {
        String choice = System.getProperty(PROPERTY, "auto").toLowerCase(Locale.ROOT);
        String disabled = disabledReason();
        if (disabled != null) {
            announce("CPU (Java2D): " + disabled);
            return null;
        }
        if (choice.equals("cpu")) {
            announce("CPU (Java2D), as set by -D" + PROPERTY + "=cpu");
            return null;
        }
        if (!hasChromium()) {
            announce("CPU (Java2D): this MCreator version has no Chromium (2026.1 or later has)");
            return null;
        }
        try {
            if (!isChromiumStarted()) {
                if (!waiting.contains(decided)) {
                    waiting.add(decided);
                }
                startProbe(host, choice.equals("chromium"));
                return null;
            }
            return new ChromiumSurface(camera, message, choice.equals("chromium"), failed);
        } catch (Exception | LinkageError error) {
            PhotonLog.warn("FX viewer: Chromium could not be started", error);
            disableChromium("Chromium could not be started (" + error + ")");
            return null;
        }
    }

    static void forget(Runnable decided) {
        waiting.remove(decided);
    }

    private static synchronized boolean isChromiumStarted() {
        return chromiumStarted;
    }

    private static synchronized void startProbe(Window host, boolean allowSoftware) {
        if (probing || host == null) { // without a window, the next viewer tries again
            return;
        }
        probing = true;
        endProbe = ChromiumProbe.start(host, allowSoftware);
    }

    static void chromiumStarts() {
        synchronized (PreviewBackend.class) {
            if (chromiumStarted) {
                return;
            }
            chromiumStarted = true;
        }
        decided();
    }

    private static void decided() {
        Runnable end;
        synchronized (PreviewBackend.class) {
            end = endProbe;
            endProbe = () -> {
            };
        }
        SwingUtilities.invokeLater(() -> {
            end.run();
            List<Runnable> previews = List.copyOf(waiting);
            waiting.clear();
            previews.forEach(Runnable::run);
        });
    }

    // Stops using Chromium for the rest of the session, because it failed or has no GPU: viewers go on with the CPU,
    // which draws the same. Once Chromium has worked in the session, a page that fails is only its own problem and only
    // it falls back to the CPU.
    static synchronized void disableChromium(String reason) {
        if (chromiumWorked) {
            PhotonLog.warn("FX viewer: one viewer fell back to the CPU renderer: %s", reason);
            return;
        }
        disabledBecause = reason;
        announce("CPU (Java2D): " + reason);
        decided();
    }

    static synchronized void chromiumWorks() {
        chromiumWorked = true;
    }

    private static synchronized String disabledReason() {
        return disabledBecause;
    }

    static synchronized void announce(String renderer) {
        if (!renderer.equals(lastAnnouncement)) {
            lastAnnouncement = renderer;
            PhotonLog.info("FX viewer renderer: %s", renderer);
        }
    }

    private static boolean hasChromium() {
        ClassLoader loader = PreviewBackend.class.getClassLoader();
        try {
            Class.forName(WEBVIEW, false, loader);
            Class.forName(CEF, false, loader);
            return true;
        } catch (ClassNotFoundException | LinkageError absent) {
            return false;
        }
    }
}
