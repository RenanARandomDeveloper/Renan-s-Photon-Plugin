package net.renan.photonplugin.viewer.ui;

import net.renan.photonplugin.io.PhotonLog;
import net.renan.photonplugin.viewer.common.render.PreviewCamera;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

// Decides how viewers are rendered. The CPU renderer works on every MCreator version; from 2026.1 on, viewers can
// use the GPU through a WebGL2 page. A ChromiumProbe checks that once per session, and viewers use the CPU until
// the verdict.
//
// The renderer JVM property (PROPERTY) forces the choice: cpu never uses Chromium; chromium also accepts software
// WebGL (SwiftShader), which auto (the default) rejects as slower than the CPU.
final class PreviewBackend {
    static final String PROPERTY = BackendChoice.PROPERTY;
    private static final String WEBVIEW = "net.mcreator.ui.chromium.WebView";
    private static final String CEF = "org.cef.CefApp";
    private static final List<Runnable> waiting = new ArrayList<>(); // only on the event thread
    private static String lastAnnouncement;
    private static Verdict verdict = Verdict.PENDING;
    private static boolean chromiumWorked;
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
        String renderer = System.getProperty(PROPERTY, "auto").toLowerCase(Locale.ROOT);
        try {
            return switch (BackendChoice.of(renderer, hasChromium(), GpuPreference.enabled(), verdict())) {
                case BackendChoice.UseCpu(String reason) -> {
                    announce("CPU (Java2D): " + reason);
                    yield null;
                }
                case BackendChoice.Check(boolean software) -> {
                    if (!waiting.contains(decided)) {
                        waiting.add(decided);
                    }
                    startProbe(host, software);
                    yield null;
                }
                case BackendChoice.Open(boolean software) -> new ChromiumSurface(camera, message, software, failed);
            };
        } catch (Exception | LinkageError error) {
            PhotonLog.warn("FX viewer: Chromium could not be started", error);
            disableChromium("Chromium could not be started (" + error + ")");
            return null;
        }
    }

    // Starts the Chromium check now, when MCreator opens a workspace, instead of with the first viewer: by the time a
    // viewer opens the verdict is usually known, so it opens on Chromium at once and not on the CPU first. Does nothing
    // where openChromium would not check either (no Chromium, CPU forced, GPU preference off) or the verdict is known.
    static void warmUp(Window host) {
        String renderer = System.getProperty(PROPERTY, "auto").toLowerCase(Locale.ROOT);
        try {
            if (BackendChoice.of(renderer, hasChromium(), GpuPreference.enabled(), verdict())
                    instanceof BackendChoice.Check(boolean software)) {
                startProbe(host, software);
            }
        } catch (Exception | LinkageError error) {
            PhotonLog.warn("FX viewer: Chromium could not be started", error);
            disableChromium("Chromium could not be started (" + error + ")");
        }
    }

    static void forget(Runnable decided) {
        waiting.remove(decided);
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
            if (verdict instanceof Verdict.Usable) {
                return;
            }
            if (verdict instanceof Verdict.Pending) {
                verdict = Verdict.USABLE;
            }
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
        verdict = new Verdict.Unusable(reason);
        announce("CPU (Java2D): " + reason);
        decided();
    }

    static synchronized void chromiumWorks() {
        chromiumWorked = true;
    }

    private static synchronized Verdict verdict() {
        return verdict;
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
