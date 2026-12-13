package net.renan.photonplugin.viewer.ui.load;

import net.renan.photonplugin.viewer.common.PreviewMode;
import net.renan.photonplugin.viewer.common.render.PreviewCamera;
import net.renan.photonplugin.viewer.common.render.PreviewDiagnostics;
import net.renan.photonplugin.viewer.common.render.asset.AssetResolver;
import net.renan.photonplugin.viewer.neo.instance.InstanceSources;
import net.renan.photonplugin.viewer.ui.RenderLoop;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

// Plays a bundled effect once per edition, in the background, off screen and at low priority, the first time that
// edition is used. cancel() stops the warm-up for good.
public final class LoadWarmup {
    private static final Set<PreviewMode> STARTED = ConcurrentHashMap.newKeySet();
    private static final int SURFACE_WIDTH = 160;
    private static final int SURFACE_HEIGHT = 120;
    private static final int POLL_MILLIS = 5;
    private static final int FRAMES_AFTER_FIRST_MILLIS = 150;
    private static final int FIRST_FRAME_TIMEOUT_MILLIS = 30_000;
    private static volatile boolean cancelled;

    private LoadWarmup() {
    }

    public static void start(PreviewMode mode, PreviewDiagnostics diagnostics) {
        if (STARTED.add(mode)) {
            Thread.ofPlatform().name("fx-viewer-load-warmup").daemon().priority(Thread.MIN_PRIORITY)
                    .start(() -> run(mode, diagnostics));
        }
    }

    public static void cancel() {
        cancelled = true;
    }

    private static void run(PreviewMode mode, PreviewDiagnostics diagnostics) {
        try {
            AssetResolver.preloadBundledAssets(diagnostics);
            if (cancelled) {
                return;
            }
            LoadedScene scene = SceneLoader.parse(WarmupScenes.bytes(mode), mode, false);
            if (!cancelled) {
                load(scene);
            }
        } catch (Throwable ignored) {
        }
    }

    // Waits for the first frame (up to the timeout), then a little longer, so the frames after it are used as well.
    private static void load(LoadedScene scene) throws InterruptedException {
        CountDownLatch firstFrame = new CountDownLatch(1);
        RenderLoop loop = new RenderLoop(new PreviewCamera(), PreviewDiagnostics.SILENT, new RenderLoop.Listener() {
            @Override
            public void frameReady() {
                firstFrame.countDown();
            }

            @Override
            public void failed(int generation, Throwable cause) {
                firstFrame.countDown();
            }
        }, Thread.MIN_PRIORITY);
        try {
            loop.resize(SURFACE_WIDTH, SURFACE_HEIGHT);
            loop.load(scene, 0L, List.of(), null, InstanceSources.none(), 0);
            await(firstFrame, FIRST_FRAME_TIMEOUT_MILLIS);
            await(new CountDownLatch(1), FRAMES_AFTER_FIRST_MILLIS);
        } finally {
            loop.stop();
        }
    }

    private static void await(CountDownLatch latch, int millis) throws InterruptedException {
        for (int waited = 0; waited < millis && !cancelled && !latch.await(POLL_MILLIS, TimeUnit.MILLISECONDS);
             waited += POLL_MILLIS) {
        }
    }
}
