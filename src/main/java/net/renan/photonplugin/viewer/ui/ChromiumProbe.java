package net.renan.photonplugin.viewer.ui;

import net.renan.photonplugin.io.PhotonLog;
import net.renan.photonplugin.viewer.common.render.PreviewCamera;

import javax.swing.*;
import java.awt.*;

// Starts Chromium once, out of sight, with the real viewer page, to find out whether the GPU viewer works before any
// viewer depends on it. The page must be on screen to load, so its browser sits in the window, under everything else
// and behind the content, at 2 pixels.
//
// A page that does not come up or stops may do better the next time, and giving Chromium up decides it for the whole
// session, so the check gets a second try before it does.
final class ChromiumProbe {
    private static final int SIZE = 2;
    private static final int ATTEMPTS = 2;

    private final JLayeredPane layers;
    private final boolean allowSoftware;
    private ChromiumSurface surface;
    private int attempts;

    private ChromiumProbe(JLayeredPane layers, boolean allowSoftware) {
        this.layers = layers;
        this.allowSoftware = allowSoftware;
    }

    static Runnable start(Window host, boolean allowSoftware) {
        if (!(host instanceof RootPaneContainer container)) {
            throw new IllegalStateException("there is no window to start Chromium in");
        }
        ChromiumProbe probe = new ChromiumProbe(container.getLayeredPane(), allowSoftware);
        probe.open();
        return probe::close;
    }

    private void open() {
        attempts++;
        surface = new ChromiumSurface(new PreviewCamera(), "", allowSoftware, this::failed);
        JComponent view = surface.component();
        view.setBounds(0, 0, SIZE, SIZE);
        layers.add(view, Integer.valueOf(JLayeredPane.FRAME_CONTENT_LAYER - 1));
    }

    private void close() {
        layers.remove(surface.component());
        surface.dispose();
    }

    private void failed(String reason, boolean retryable) {
        String verdict = reason;
        if (retryable && attempts < ATTEMPTS) {
            PhotonLog.warn("FX viewer: the Chromium check failed (%s); trying once more", reason);
            close();
            try {
                open();
                return;
            } catch (RuntimeException | LinkageError error) {
                verdict = "Chromium could not be started (" + error + ")";
            }
        }
        PreviewBackend.disableChromium(verdict);
    }
}
