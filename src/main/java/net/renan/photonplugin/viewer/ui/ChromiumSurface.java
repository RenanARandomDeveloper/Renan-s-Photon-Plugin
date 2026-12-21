package net.renan.photonplugin.viewer.ui;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import net.mcreator.Launcher;
import net.mcreator.ui.chromium.CefUtils;
import net.mcreator.ui.chromium.WebView;
import net.mcreator.ui.init.L10N;
import net.renan.photonplugin.io.PhotonLog;
import net.renan.photonplugin.viewer.chromium.GpuRasterizer;
import net.renan.photonplugin.viewer.chromium.PageBridge;
import net.renan.photonplugin.viewer.chromium.PageChannel;
import net.renan.photonplugin.viewer.chromium.PageHost;
import net.renan.photonplugin.viewer.common.render.PreviewCamera;
import net.renan.photonplugin.viewer.common.render.Rasterizer;

import javax.swing.*;
import java.awt.*;
import java.awt.event.HierarchyEvent;
import java.awt.image.BufferedImage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

// GPU viewer: an MCreator WebView running photonviewer/viewer.html, which draws a GpuRasterizer's frames with
// WebGL2 and returns camera gestures. Frames, state and reports go through the PageHost, not MCreator's JavaScript
// bridge; the only script hands the page its token, as a fallback.
//
// If the page cannot use the GPU, fails or does not come up, failed is called once. Runs on the event thread,
// except the Chromium callbacks and the token script (executeScript blocks).
final class ChromiumSurface implements PreviewSurface {
    // From MCreator 2026.2 on, resources are served at http://mcreator/; 2026.1 serves at classloader://.
    private static final long FIRST_HTTP_RESOURCES = 202_600_200_000L;
    private static final String PAGE = (Launcher.version.versionlong >= FIRST_HTTP_RESOURCES
            ? "http://mcreator/" : "classloader://") + "photonviewer/viewer.html";
    private static final int START_TIMEOUT_MILLIS = 20_000;
    private static final int FRAME_TIMEOUT_MILLIS = 10_000;
    // WebView.executeScript waits up to 10 seconds for the page to answer; a script that takes longer than this means the
    // page has no window.cefQuery.
    private static final long SLOW_SCRIPT_MILLIS = 2_000;
    // After its first frame, a page on screen is checked every WATCH_MILLIS and given up on if it has stopped (see
    // PageChannel.pageResponds) for STALL_NANOS. A page that did not even start is covered by the timeouts above.
    private static final int WATCH_MILLIS = 5_000;
    private static final long STALL_NANOS = 10_000_000_000L;
    private static final Gson JSON = new Gson();
    private static final AtomicInteger OPENED = new AtomicInteger();

    // Numbers this viewer's lines in the log, so the lives of several open viewers can be told apart.
    private final int number = OPENED.incrementAndGet();
    private final long openedAt = System.nanoTime();
    private final PageChannel channel = new PageChannel();
    private final ExecutorService scripts = Executors.newSingleThreadExecutor(
            task -> Thread.ofPlatform().daemon().name("fx-viewer-page").unstarted(task));
    private final WebView view;
    private final Failure failed;
    private final boolean allowSoftware;
    private final String hint = L10N.t("plugin.photon.resourcemenu.fx.viewer.controls_hint");
    private final String badge = L10N.t("plugin.photon.resourcemenu.fx.viewer.paused_badge");
    private final Timer startTimeout = new Timer(START_TIMEOUT_MILLIS,
            e -> fail("the page did not start in time (page " + pageState() + ")", true));
    private final Timer frameTimeout = new Timer(FRAME_TIMEOUT_MILLIS, e -> fail("no frame reached the page", true));
    private final Timer pageWatch = new Timer(WATCH_MILLIS, e -> checkPage());
    private volatile boolean loaded;
    // written on the Chromium thread, read on the event thread
    private volatile long gpuTimeMicros = GPU_PENDING;
    private volatile boolean gpuTimeApproximate;
    private long shownAt = System.nanoTime();
    private String message;
    private boolean paused;
    private boolean showing;
    private volatile boolean ready;
    private boolean showsScene;
    private boolean drawn;
    private volatile boolean finished;
    private boolean disposed;
    // What the viewer shows while the page is not up yet; null when the WebView is on its own (see Stage)
    private Stage stage;

    ChromiumSurface(PreviewCamera camera, String message, boolean allowSoftware, Failure failed) {
        this.message = message;
        this.allowSoftware = allowSoftware;
        this.failed = failed;
        view = new WebView(PAGE);
        try {
            channel.attach(view, new PageBridge(camera, new PageBridge.Listener() {
                @Override
                public void ready(String renderer, String version, int features, String note) {
                    channel.setFeatures(features); // before the first frame is made
                    SwingUtilities.invokeLater(() -> onReady(renderer, version, note));
                }

                @Override
                public void unsupported(String reason, String renderer) {
                    fail(renderer.isEmpty() || reason.contains(renderer) ? reason : reason + " (" + renderer + ")", false);
                }

                @Override
                public void failed(String reason) {
                    fail(reason, true);
                }

                @Override
                public void drawn() {
                    SwingUtilities.invokeLater(ChromiumSurface.this::onDrawn);
                }

                @Override
                public void gpuTime(long micros, boolean approximate) {
                    gpuTimeApproximate = approximate;
                    gpuTimeMicros = micros < 0 ? GPU_UNAVAILABLE : micros;
                }
            }));
            PageHost.register(channel);
            view.addLoadListener(() -> {
                loaded = true;
                run(this::start);
            });
        } catch (RuntimeException | LinkageError error) {
            PageHost.unregister(channel);
            scripts.shutdownNow();
            view.close();
            throw error;
        }
        if (CefUtils.useOSR()) {
            // a windowless WebView is a Swing component, so a cover can sit over it; a native one cannot be covered
            stage = new Stage(view, () -> message);
        }
        publish();
        startTimeout.setRepeats(false);
        frameTimeout.setRepeats(false);
        view.addHierarchyListener(e -> {
            if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0) {
                watchStart();
                watchFrames();
                pushVisibility();
            }
        });
    }

    // Gives the page time to come up, counted only while the viewer is on screen: Chromium may hold back a page nobody
    // sees (viewer in an unselected tab), and that is not a failure.
    private void watchStart() {
        if (ready || finished) {
            return;
        }
        if (view.isShowing()) {
            startTimeout.restart();
        } else {
            startTimeout.stop();
        }
    }

    // With a scene shown, the first frame must reach the page soon, otherwise the GPU viewer would stay blank with
    // nobody knowing. Counted only on screen and only until a frame is drawn.
    private void watchFrames() {
        if (showsScene && ready && !drawn && !finished && view.isShowing()) {
            frameTimeout.restart();
        } else {
            frameTimeout.stop();
        }
    }

    @Override
    public JComponent component() {
        return stage != null ? stage : view;
    }

    @Override
    public Rasterizer newRasterizer() {
        return new GpuRasterizer(channel);
    }

    @Override
    public void showMessage(String text) {
        message = text;
        showsScene = false;
        watchFrames();
        publish();
    }

    @Override
    public void showScene() {
        message = null;
        showsScene = true;
        watchFrames();
        publish();
    }

    @Override
    public void showFrame(BufferedImage frame) {
    }

    @Override
    public void setPaused(boolean paused) {
        this.paused = paused;
        publish();
    }

    @Override
    public long gpuTimeMicros() {
        return gpuTimeMicros;
    }

    @Override
    public boolean gpuTimeApproximate() {
        return gpuTimeApproximate;
    }

    // Whether the page has drawn a frame: one that fails after that worked for a while, which is not what one that never
    // drew a frame says about the next page.
    boolean hasDrawn() {
        return drawn;
    }

    // The viewer has left the screen and may come back (see Parking): the page is told it is hidden, so it stops asking
    // for frames, and nothing is counted against it meanwhile. False if the surface has already ended, which the caller
    // must treat as one to discard.
    boolean park() {
        if (finished) {
            return false;
        }
        startTimeout.stop();
        frameTimeout.stop();
        showing = false;
        publish();
        return true;
    }

    // The viewer is back: the page learns whether it is on screen (the viewer may still be hidden, as when it is in a
    // tab that is not selected) and the checks that count only on screen start again. False if the surface has ended.
    boolean unpark() {
        if (finished) {
            return false;
        }
        pushVisibility();
        watchStart();
        watchFrames();
        return true;
    }

    // Ends the surface; calling it again does nothing.
    @Override
    public void dispose() {
        if (disposed) {
            return;
        }
        disposed = true;
        finished = true;
        startTimeout.stop();
        frameTimeout.stop();
        pageWatch.stop();
        PageHost.unregister(channel);
        scripts.shutdownNow();
        view.close();
    }

    private String pageState() {
        return (loaded ? "loaded" : "not loaded") + (channel.contacted() ? ", reached Java" : ", never reached Java");
    }

    // Tells the page all it shows. The page long-polls it, so it gets there whenever it is up and as often as it
    // changes; there is nothing to resend once it is ready.
    private void publish() {
        JsonObject state = new JsonObject();
        state.addProperty("hint", hint);
        state.addProperty("badge", badge);
        state.addProperty("software", allowSoftware);
        state.addProperty("scene", showsScene);
        state.addProperty("message", message == null ? "" : message);
        state.addProperty("paused", paused);
        state.addProperty("visible", showing);
        channel.state(state.toString());
    }

    // Hands the page its token with a script, as a fallback: the page normally asks for it itself (PageHost, "hello"),
    // which does not wait for MCreator's own script on the loaded page. Starting a page that has started is harmless.
    private void start() {
        if (!ready && !finished) {
            script("photonView.start",
                    "window.photonView && photonView.start(" + JSON.toJson(channel.token()) + ")");
        }
    }

    private void onReady(String renderer, String version, String note) {
        if (finished) {
            return;
        }
        ready = true;
        startTimeout.stop();
        if (stage != null) {
            stage.uncover();
        }
        PreviewBackend.announce("Chromium (GPU), " + version + " on " + renderer
                + (note.isEmpty() ? "" : "; " + note));
        watchFrames();
        PreviewBackend.chromiumStarts();
    }

    // Tells the page whether it is on screen: a page nobody sees stops receiving frames.
    private void pushVisibility() {
        showing = view.isShowing();
        if (showing) {
            shownAt = System.nanoTime();
        }
        publish();
    }

    // A page that has drawn before and is on screen must be asking for frames and drawing them; if it is not, it has
    // stopped (renderer or GPU process gone, page script stuck) without Chromium or the page saying so, and the viewer
    // would stay blank for good. The CPU surface takes over, as for any other failure. Only counted once the viewer has
    // been on screen for the whole stall time, which gives the page time to wake up when it is shown again.
    private void checkPage() {
        if (finished || !view.isShowing() || System.nanoTime() - shownAt < STALL_NANOS) {
            return;
        }
        if (!channel.pageResponds(STALL_NANOS)) {
            fail("the page stopped asking for frames or drawing them", true);
        }
    }

    private void onDrawn() {
        if (!finished && !drawn) {
            drawn = true;
            frameTimeout.stop();
            pageWatch.start();
            PreviewBackend.chromiumWorks();
        }
    }

    private void script(String name, String javaScript) {
        long began = System.nanoTime();
        view.executeScript(javaScript, WebView.JSExecutionType.LOCAL_SAFE);
        // only the name of the call is logged: its arguments include the page's private token
        warnIfSlow(name, began);
    }

    private void warnIfSlow(String what, long beganNanos) {
        long millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - beganNanos);
        if (millis >= SLOW_SCRIPT_MILLIS) {
            PhotonLog.warn("FX viewer #%s (Chromium): %s took %s ms; the page is slow to answer or is not answering",
                    number, what, millis);
        }
    }

    private void run(Runnable step) {
        try {
            scripts.execute(() -> {
                try {
                    step.run();
                } catch (RuntimeException | LinkageError error) {
                    fail("Chromium error: " + error, false);
                }
            });
        } catch (RuntimeException shutDown) {
            // the surface has already been discarded
        }
    }

    // Reports, once, that the GPU viewer cannot be used. Can be called from any thread.
    private void fail(String reason, boolean retryable) {
        // logged here, not on the event thread, so that it is recorded even if that thread is the one that is stuck
        PhotonLog.warn("FX viewer #%s (Chromium): failed, %s ms after opening: %s", number,
                TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - openedAt), reason);
        SwingUtilities.invokeLater(() -> {
            if (!finished) {
                finished = true;
                startTimeout.stop();
                frameTimeout.stop();
                pageWatch.stop();
                failed.accept(reason, retryable);
            }
        });
    }

    // retryable: the failure may be gone the next time (a page that did not come up or stopped), as opposed to one that
    // will come again (this GPU has no WebGL2).
    @FunctionalInterface
    interface Failure {
        void accept(String reason, boolean retryable);
    }

    // The WebView plus a cover over it: until the page is up the WebView shows the theme's background (dark, nearly
    // black), a flash before the page's own. The cover has the page's colors and the same message, so the viewer
    // looks the same as the CPU one it replaces. It goes away shortly after the page reports ready, which leaves
    // the page time to paint its first frame under it.
    private static final class Stage extends JPanel {
        private static final Color BACKGROUND = new Color(0x2b2f36);
        private static final Color MESSAGE = new Color(0xa8adb5);
        private static final int UNCOVER_DELAY_MILLIS = 150;

        private final JComponent cover;

        Stage(JComponent view, java.util.function.Supplier<String> message) {
            super(null);
            setOpaque(true);
            setBackground(BACKGROUND);
            cover = new JComponent() {
                @Override
                protected void paintComponent(Graphics g) {
                    g.setColor(BACKGROUND);
                    g.fillRect(0, 0, getWidth(), getHeight());
                    String text = message.get();
                    if (text != null && !text.isEmpty()) {
                        g.setFont(getFont().deriveFont(12f));
                        g.setColor(MESSAGE);
                        FontMetrics metrics = g.getFontMetrics();
                        g.drawString(text, Math.max(0, (getWidth() - metrics.stringWidth(text)) / 2),
                                (getHeight() + metrics.getAscent() - metrics.getDescent()) / 2);
                    }
                }
            };
            cover.setOpaque(true);
            add(cover); // first: on top
            add(view);
        }

        void uncover() {
            Timer timer = new Timer(UNCOVER_DELAY_MILLIS, e -> {
                remove(cover);
                revalidate();
                repaint();
            });
            timer.setRepeats(false);
            timer.start();
        }

        @Override
        public void doLayout() {
            for (Component child : getComponents()) {
                child.setBounds(0, 0, getWidth(), getHeight());
            }
        }
    }
}
