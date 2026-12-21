package net.renan.photonplugin.viewer.ui;

import net.mcreator.ui.init.L10N;
import net.renan.photonplugin.io.PhotonLog;
import net.renan.photonplugin.viewer.common.PreviewMode;
import net.renan.photonplugin.viewer.common.render.*;
import net.renan.photonplugin.viewer.common.render.asset.AssetResolver;
import net.renan.photonplugin.viewer.common.render.texture.TextureCache;
import net.renan.photonplugin.viewer.common.sim.PreviewMotion;
import net.renan.photonplugin.viewer.common.sim.PreviewMotionAdvice;
import net.renan.photonplugin.viewer.common.sim.PreviewSimulation;
import net.renan.photonplugin.viewer.forge.render.ForgeTextures;
import net.renan.photonplugin.viewer.forge.sim.ForgeSimulation;
import net.renan.photonplugin.viewer.neo.instance.InstanceSources;
import net.renan.photonplugin.viewer.neo.pack.FxPackArchive;
import net.renan.photonplugin.viewer.neo.render.MeshCache;
import net.renan.photonplugin.viewer.neo.render.NeoItemGatherer;
import net.renan.photonplugin.viewer.neo.render.NeoLibraryResolver;
import net.renan.photonplugin.viewer.neo.sim.FxSceneSimulation;
import net.renan.photonplugin.viewer.neo.sim.NeoPreviewSimulation;
import net.renan.photonplugin.viewer.ui.load.LoadedScene;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Consumer;
import java.util.function.Supplier;

// The viewer's render thread: simulates and draws the scene at up to 60 frames per second and hands the result to the
// event thread through the Listener. Commands (restart, pause, new seed) go into a queue and only run on this thread,
// so the simulation is never touched by two threads.
public final class RenderLoop {
    private static final int MAX_FPS = 60;
    private static final long FRAME_PERIOD_NANOS = 1_000_000_000L / MAX_FPS;
    private static final int MAX_EASE_STEPS = 1_000;

    private final PreviewCamera camera;
    private final PreviewDiagnostics diagnostics;
    private final Listener listener;
    private final int threadPriority;
    // null until the user picks a path; then it applies to every effect that has a trail or a beam
    private volatile PreviewMotion chosenMotion;
    private volatile int surfaceWidth;
    private volatile int surfaceHeight;
    private volatile Supplier<Rasterizer> rasterizers = SoftRasterizer::new;
    private Worker worker;

    public RenderLoop(PreviewCamera camera, PreviewDiagnostics diagnostics, Listener listener) {
        this(camera, diagnostics, listener, Thread.NORM_PRIORITY);
    }

    public RenderLoop(PreviewCamera camera, PreviewDiagnostics diagnostics, Listener listener, int threadPriority) {
        this.camera = camera;
        this.diagnostics = diagnostics;
        this.listener = listener;
        this.threadPriority = threadPriority;
    }

    public void rasterizeWith(Supplier<Rasterizer> rasterizers) {
        this.rasterizers = rasterizers;
    }

    public void resize(int width, int height) {
        surfaceWidth = width;
        surfaceHeight = height;
    }

    public void load(LoadedScene scene, long seed, List<File> assetsRoots, FxPackArchive pack, InstanceSources sources,
                     int generation) {
        stop();
        worker = new Worker();
        worker.commands.add(w -> w.load(scene, seed, assetsRoots, pack, sources, generation));
        worker.thread.start();
    }

    // The old thread is interrupted and abandoned: it finishes on its own. That is why each load creates a new Worker.
    public void stop() {
        Worker old = worker;
        worker = null;
        if (old != null) {
            old.stopped = true;
            old.thread.interrupt();
        }
    }

    Snapshot takeFrame(int generation) {
        return worker == null ? null : worker.frames.take(generation);
    }

    void restart() {
        send(w -> {
            w.simulation.restart();
            w.paused = true;
            w.lastFrameNanos = 0;
        });
    }

    // The path the user picked for effects that need movement to show (trails, beams); it stays for the next effects.
    // Restarts the effect on the new path and plays it.
    void setPreviewMotion(PreviewMotion motion) {
        PreviewMotion picked = motion == null ? PreviewMotion.NONE : motion;
        chosenMotion = picked;
        send(w -> {
            w.simulation.setPreviewMotion(picked);
            w.simulation.restart();
            w.paused = false;
            w.lastFrameNanos = 0;
        });
    }

    void windDown() {
        send(w -> w.simulation.windDown());
    }

    void simulateTo(float targetTicks) {
        send(w -> w.simulation.simulateTo(targetTicks));
    }

    void reseed(long seed) {
        send(w -> {
            float currentTime = w.simulation.playbackTime();
            w.simulation.setSeed(seed);
            w.simulation.simulateTo(currentTime);
        });
    }

    void setPaused(boolean paused) {
        send(w -> {
            w.paused = paused;
            w.lastFrameNanos = 0;
        });
    }

    private void send(Consumer<Worker> command) {
        if (worker != null && !worker.stopped) {
            worker.commands.add(command);
        }
    }

    public interface Listener {
        void frameReady();

        void failed(int generation, Throwable cause);

        // Called from the render thread after a load: what the effect needs and the path now playing
        default void motionAdvice(int generation, PreviewMotionAdvice advice, PreviewMotion motion) {
        }
    }

    // cpuTimeMicros is the simulation tick time; renderTimeMicros, that of describing/drawing the frame (on the GPU,
    // only the Java side). image is null when the rasterizer shows the frame on its own.
    record Snapshot(int generation, BufferedImage image, float playbackTime, long seed,
                    long cpuTimeMicros, long renderTimeMicros, double fps, int particleCount, boolean paused) {
    }

    // Hands the newest frame to the event thread. Three images are enough: one on display, one waiting to be shown and
    // one being drawn. A frame from an old generation (scene already replaced) is discarded.
    private static final class Frames {
        private final BufferedImage[] pool = new BufferedImage[3];
        private BufferedImage shown;
        private Snapshot ready;
        private boolean wakePending;

        synchronized BufferedImage acquire(int width, int height) {
            for (int i = 0; i < pool.length; i++) {
                BufferedImage image = pool[i];
                if (image != null && (image == shown || ready != null && image == ready.image())) {
                    continue;
                }
                if (image == null || image.getWidth() != width || image.getHeight() != height) {
                    pool[i] = image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
                }
                return image;
            }
            throw new IllegalStateException(L10N.t("plugin.photon.resourcemenu.fx.viewer.error.no_frame_buffer"));
        }

        // Returns true only on the first publication after the last take, so the event thread is woken once per
        // consumed frame and not per produced frame.
        synchronized boolean publish(Snapshot snapshot) {
            ready = snapshot;
            boolean wake = !wakePending;
            wakePending = true;
            return wake;
        }

        synchronized Snapshot take(int generation) {
            wakePending = false;
            Snapshot snapshot = ready;
            ready = null;
            if (snapshot == null || snapshot.generation() != generation) {
                return null;
            }
            shown = snapshot.image();
            return snapshot;
        }
    }

    private final class Worker implements Runnable {
        final Queue<Consumer<Worker>> commands = new ConcurrentLinkedQueue<>();
        final Thread thread = Thread.ofPlatform().name("fx-viewer-render").daemon().priority(threadPriority)
                .unstarted(this);
        final Frames frames = new Frames();
        volatile boolean stopped;

        private PreviewSimulation simulation;
        private Java2DFxRenderer renderer;
        private Rasterizer rasterizer;
        private int generation;
        private boolean showsItself;
        private boolean paused;
        private boolean framed;
        private boolean ready;
        private boolean dirty;
        private long lastFrameNanos;
        // When the last frame was drawn, for the fps readout only; 0 after an idle spell (see drawFrame)
        private long lastDrawNanos;
        private double smoothedFps;
        private int drawnRevision;
        private int drawnWidth;
        private int drawnHeight;

        @Override
        public void run() {
            long deadline = System.nanoTime();
            try {
                while (!stopped) {
                    for (Consumer<Worker> c = commands.poll(); c != null && !stopped; c = commands.poll()) {
                        execute(c);
                    }
                    if (!stopped) {
                        drawFrame();
                        // only waits for the next deadline when it is ready (or has no size); on the initial framing it
                        // runs without pause
                        deadline = ready || surfaceWidth <= 0 || surfaceHeight <= 0 ? pace(deadline) : System.nanoTime();
                    }
                }
            } catch (Throwable fatal) {
                fail("render loop", fatal);
            } finally {
                stopped = true;
                simulation = null;
                renderer = null;
                rasterizer = null;
            }
        }

        private void execute(Consumer<Worker> command) {
            try {
                command.accept(this);
                dirty = true;
            } catch (Throwable error) {
                fail("command", error);
            }
        }

        private void load(LoadedScene scene, long seed, List<File> assetsRoots, FxPackArchive pack,
                          InstanceSources sources, int generation) {
            this.generation = generation;
            PreviewMode mode = scene instanceof LoadedScene.Forge ? PreviewMode.FORGE : PreviewMode.NEOFORGE;
            AssetResolver resolver = new AssetResolver(assetsRoots, pack, diagnostics, mode);
            TextureCache textures = new TextureCache(resolver, diagnostics);
            PreviewSimulation loaded = switch (scene) {
                case LoadedScene.Neo neo -> {
                    MeshCache meshCache = new MeshCache(resolver, diagnostics);
                    textures.setLibraryResolver(new NeoLibraryResolver(resolver, diagnostics));
                    yield new NeoPreviewSimulation(
                            new FxSceneSimulation(neo.scene(), seed, meshCache, sources.subEffectResolver()),
                            new NeoItemGatherer(meshCache));
                }
                case LoadedScene.Forge forge -> {
                    for (String reference : forge.scene().generatedTextures) {
                        textures.putGenerated(reference, ForgeTextures.image(reference));
                    }
                    for (String note : forge.scene().notes) {
                        diagnostics.warn("FX viewer (1.20.1): " + note);
                    }
                    yield new ForgeSimulation(forge.scene(), seed);
                }
            };
            rasterizer = rasterizers.get();
            showsItself = rasterizer.showsItself();
            renderer = new Java2DFxRenderer(textures, diagnostics, rasterizer);
            simulation = loaded;
            applyMotion(loaded);
            camera.frame(null);
            framed = false;
            ready = false;
            paused = false;
            lastFrameNanos = 0;
            lastDrawNanos = 0;
            smoothedFps = 0;
        }

        // Trails and beams draw nothing standing still, so an effect that needs movement gets the user's path, or a
        // circle if none was picked. A path from the start-up properties is left as it is.
        private void applyMotion(PreviewSimulation loaded) {
            PreviewMotionAdvice advice = loaded.motionAdvice();
            PreviewMotion motion = loaded.previewMotion();
            PreviewMotion picked = chosenMotion;
            if (advice.offersOptions() && picked != null) {
                motion = picked;
            } else if (advice.needsAction() && !motion.active()) {
                motion = PreviewMotion.circle(2f, 3f);
            }
            if (motion != loaded.previewMotion()) {
                loaded.setPreviewMotion(motion);
                loaded.restart();
            }
            listener.motionAdvice(generation, advice, motion);
        }

        // Paused, with no pending command and with the same camera and size as the last frame, there is nothing new to
        // draw.
        private boolean isIdle(int width, int height) {
            return paused && !dirty && framed && width == drawnWidth && height == drawnHeight
                    && camera.revision() == drawnRevision && !camera.isAnimating()
                    && simulation.groundForecastReady();
        }

        private void drawFrame() {
            int width = surfaceWidth;
            int height = surfaceHeight;
            if (width <= 0 || height <= 0) {
                return;
            }
            if (isIdle(width, height)) {
                // nothing to draw, so the time until the next frame (a camera move) is not slowness
                lastDrawNanos = 0;
                return;
            }
            if (!rasterizer.wantsFrame()) {
                return;
            }
            try {
                if (!ready) {
                    if (!settle()) {
                        return;
                    }
                    width = surfaceWidth;
                    height = surfaceHeight;
                    if (width <= 0 || height <= 0) {
                        return;
                    }
                }
                long now = System.nanoTime();
                float dtSeconds = lastFrameNanos == 0 ? 0f : (now - lastFrameNanos) / 1_000_000_000f;
                lastFrameNanos = now;

                // Paused, frames are only drawn when something changes, so the gap since the last one is idle time and
                // not a slow frame: the first frame after it counts as one frame period, the following ones as they are.
                double fpsDt = lastDrawNanos != 0 ? (now - lastDrawNanos) / 1e9
                        : paused ? FRAME_PERIOD_NANOS / 1e9 : 0;
                lastDrawNanos = now;

                long tickMicros = 0;
                if (!paused && ready) {
                    long tickStart = System.nanoTime();
                    // the simulation runs in 1/20 s ticks; dt is capped at 0.25 s so a long pause (hidden window) does
                    // not become a jump
                    simulation.tick(Math.min(dtSeconds, 0.25f) * 20f);
                    tickMicros = (System.nanoTime() - tickStart) / 1000;
                }

                BufferedImage image = showsItself ? null : frames.acquire(width, height);
                long renderStart = System.nanoTime();
                synchronized (camera) {
                    if (stopped) {
                        return;
                    }
                    camera.applyPendingFrame(width, height);
                }
                PreviewCamera view = camera.snapshot();
                Graphics2D g2 = image == null ? null : image.createGraphics();
                try {
                    simulation.render(renderer, g2, width, height, view);
                } finally {
                    if (g2 != null) {
                        g2.dispose();
                    }
                }
                long renderMicros = (System.nanoTime() - renderStart) / 1000;

                if (!ready) {
                    if (!framed || camera.isAnimating()) {
                        return;
                    }
                    ready = true;
                    lastFrameNanos = 0;
                    smoothedFps = 0;
                } else if (fpsDt > 0 && fpsDt <= 0.25) {
                    // exponential moving average (90% of the previous, 10% of the instantaneous), capped at MAX_FPS;
                    // frames with dt outside (0, 0.25 s] do not count
                    double instantFps = 1.0 / fpsDt;
                    smoothedFps = Math.min(smoothedFps <= 0 ? instantFps : smoothedFps * 0.9 + instantFps * 0.1, MAX_FPS);
                }
                dirty = false;
                drawnRevision = view.revision();
                drawnWidth = width;
                drawnHeight = height;
                if (!stopped && frames.publish(new Snapshot(generation, image, simulation.playbackTime(),
                        simulation.seed(), tickMicros, renderMicros, smoothedFps, simulation.particleCount(),
                        paused))) {
                    listener.frameReady();
                }
            } catch (Throwable error) {
                fail("frame", error);
            }
        }

        // Preparation before the first frame: finishes the ground prediction (to frame the camera on the scene bounds)
        // and lets the framing animation end. Returns false if there was a stop, zero size or a pending command; the
        // next cycle tries again.
        private boolean settle() {
            while (!simulation.groundForecastReady()) {
                if (stopped || surfaceWidth <= 0 || surfaceHeight <= 0 || !commands.isEmpty()) {
                    return false;
                }
                simulation.advanceGroundForecast();
            }
            if (!framed) {
                float[] bounds = simulation.predictGround().bounds();
                synchronized (camera) {
                    if (stopped || surfaceWidth <= 0 || surfaceHeight <= 0) {
                        return false;
                    }
                    camera.applyPendingFrame(surfaceWidth, surfaceHeight);
                    camera.frame(bounds);
                    framed = true;
                }
            }
            for (int step = 0; camera.isAnimating(); step++) {
                int width = surfaceWidth;
                int height = surfaceHeight;
                synchronized (camera) {
                    if (stopped || step == MAX_EASE_STEPS || width <= 0 || height <= 0) {
                        return false;
                    }
                    camera.applyPendingFrame(width, height);
                }
            }
            return true;
        }

        private void fail(String what, Throwable error) {
            simulation = null;
            renderer = null;
            if (stopped) {
                return;
            }
            stopped = true;
            try {
                PhotonLog.error("%s", "FX viewer render thread: " + what + " failed", error);
            } catch (Throwable loggingFailed) {
            }
            listener.failed(generation, error);
        }

        // Holds 60 frames per second by sleeping until the deadline. If it ran late, it does not accumulate debt: the
        // deadline restarts from now.
        private long pace(long previousDeadline) {
            long deadline = previousDeadline + FRAME_PERIOD_NANOS;
            long sleepNanos = deadline - System.nanoTime();
            if (sleepNanos > 0) {
                LockSupport.parkNanos(sleepNanos);
                return deadline;
            }
            return System.nanoTime();
        }
    }
}
