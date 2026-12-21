package net.renan.photonplugin.viewer.ui;

import net.mcreator.ui.init.L10N;
import net.renan.photonplugin.io.PhotonLog;
import net.renan.photonplugin.viewer.chromium.GpuUnsupportedException;
import net.renan.photonplugin.viewer.common.PreviewMode;
import net.renan.photonplugin.viewer.common.io.BoundedIO;
import net.renan.photonplugin.viewer.common.render.PreviewCamera;
import net.renan.photonplugin.viewer.common.render.PreviewDiagnostics;
import net.renan.photonplugin.viewer.common.sim.PreviewMotion;
import net.renan.photonplugin.viewer.common.sim.PreviewMotionAdvice;
import net.renan.photonplugin.viewer.neo.instance.InstanceSources;
import net.renan.photonplugin.viewer.neo.instance.ResourceId;
import net.renan.photonplugin.viewer.neo.pack.FxPackArchive;
import net.renan.photonplugin.viewer.ui.load.LoadWarmup;
import net.renan.photonplugin.viewer.ui.load.LoadedScene;
import net.renan.photonplugin.viewer.ui.load.SceneLoader;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.io.File;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.function.Supplier;

@SuppressWarnings("serial")
public final class FXPreviewPanel extends JPanel {
    private static final String FXPROJ_EXTENSION = ".fxproj";
    private static final long MAX_SCENE_BYTES = 64L << 20;
    private static final int MAX_CHROMIUM_RETRIES = 1;
    private static final PreviewDiagnostics DIAGNOSTICS = PhotonLog::warn;

    private final Supplier<List<File>> assetsRootsGetter;
    private final PreviewMode mode;
    private final PreviewCamera camera = new PreviewCamera();
    private final RenderLoop renderLoop;
    private final EffectBar effectBar;
    private final MotionBar motionBar;
    private final SceneInfoPanel info;
    private final Action exitFullscreenAction = new AbstractAction() {
        @Override
        public void actionPerformed(ActionEvent e) {
            toggleFullscreen();
        }
    };
    private final ComponentListener surfaceResized = new ComponentAdapter() {
        @Override
        public void componentResized(ComponentEvent e) {
            renderLoop.resize(e.getComponent().getWidth(), e.getComponent().getHeight());
        }
    };
    private final Runnable backendDecided = this::onBackendDecided;
    // A Chromium page of a viewer that has left the screen stays as this panel's surface for a while (see Parking).
    private final Parking parking = new Parking(Parking.PARK_MILLIS, this::discardParked);
    private volatile PreviewSurface surface;
    private State state = State.EMPTY;
    private File currentFile;
    private FxPackArchive currentPack;
    private int loadToken;
    private boolean paused;
    private File detachedFile;
    private int chromiumRetries;

    public FXPreviewPanel(Supplier<List<File>> assetsRootsGetter) {
        this(assetsRootsGetter, PreviewMode.NEOFORGE);
    }

    public FXPreviewPanel(Supplier<List<File>> assetsRootsGetter, PreviewMode mode) {
        super(new BorderLayout());
        this.assetsRootsGetter = assetsRootsGetter;
        this.mode = Objects.requireNonNull(mode, "mode");
        LoadWarmup.start(mode, DIAGNOSTICS);
        setPreferredSize(new Dimension(340, 400));
        setMinimumSize(new Dimension(220, 200));
        setOpaque(true);
        setBackground(RenderCanvas.BACKGROUND);

        renderLoop = new RenderLoop(camera, DIAGNOSTICS, new RenderLoop.Listener() {
            @Override
            public void frameReady() {
                SwingUtilities.invokeLater(FXPreviewPanel.this::onFrame);
            }

            @Override
            public void failed(int generation, Throwable cause) {
                SwingUtilities.invokeLater(() -> showRenderFailure(generation, cause));
            }

            @Override
            public void motionAdvice(int generation, PreviewMotionAdvice advice, PreviewMotion motion) {
                SwingUtilities.invokeLater(() -> showMotion(generation, advice, motion));
            }
        });
        renderLoop.rasterizeWith(() -> surface.newRasterizer());
        install(cpuSurface());
        effectBar = new EffectBar(this::loadPackEffect);
        info = new SceneInfoPanel(this::restart, this::togglePlayPause, this::stop, renderLoop::simulateTo, renderLoop::reseed);

        motionBar = new MotionBar(this::pickMotion);
        // hidden bars take no height, so a plain effect shows neither
        JPanel bars = new JPanel(new BorderLayout());
        bars.setOpaque(false);
        bars.add(effectBar, BorderLayout.NORTH);
        bars.add(motionBar, BorderLayout.CENTER);
        add(bars, BorderLayout.NORTH);
        add(info, BorderLayout.SOUTH);

        exitFullscreenAction.setEnabled(false);
        getInputMap(WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "photon.preview.exitFullscreen");
        getActionMap().put("photon.preview.exitFullscreen", exitFullscreenAction);
    }

    private static boolean isFxProject(File file) {
        return file.getName().toLowerCase(Locale.ROOT).endsWith(FXPROJ_EXTENSION);
    }

    private static String failure(Throwable cause) {
        String detail = cause.getMessage() != null ? cause.getMessage() : cause.getClass().getSimpleName();
        return L10N.t("plugin.photon.resourcemenu.fx.viewer.load_failed") + ": " + detail;
    }

    public void setSelectedFile(File file) {
        if (Objects.equals(file, currentFile)) {
            return;
        }
        currentFile = file;
        currentPack = null;
        effectBar.clear();
        motionBar.hideBar();
        int token = ++loadToken;

        if (file == null) {
            renderLoop.stop();
            showEmpty();
            return;
        }

        beginLoading();
        if (FxPackArchive.isFxPack(file)) {
            if (mode == PreviewMode.NEOFORGE) {
                loadPack(file, token);
            } else {
                failLoad(file, SceneLoader.fxPackNotSupported(mode));
            }
        } else {
            boolean project = isFxProject(file);
            ResourceId as = InstanceSources.idOf(file);
            startSceneLoad(token, file.getAbsolutePath().hashCode(), null,
                    sources -> SceneLoader.parse(BoundedIO.readAll(file.toPath(), MAX_SCENE_BYTES), mode, project, sources, as), file);
        }
    }

    private void beginLoading() {
        LoadWarmup.cancel();
        renderLoop.stop();
        enter(State.LOADING);
        motionBar.hideBar();
        info.reset();
        surface.showMessage(L10N.t("plugin.photon.resourcemenu.fx.viewer.loading"));
    }

    private void loadPack(File file, int token) {
        async(token, file, () -> FxPackArchive.read(file), pack -> {
            if (pack.effects().isEmpty()) {
                showError(L10N.t("plugin.photon.resourcemenu.fx.viewer.pack_empty"));
                return;
            }
            currentPack = pack;
            effectBar.setEffects(pack.effects());
            loadPackEffect(pack.effects().get(0));
        });
    }

    private void loadPackEffect(FxPackArchive.Effect effect) {
        FxPackArchive pack = currentPack;
        if (pack == null) {
            return;
        }
        File file = currentFile;
        int token = ++loadToken;
        beginLoading();
        ResourceId as = ResourceId.tryParse(effect.id());
        startSceneLoad(token, (file.getAbsolutePath() + "|" + effect.id()).hashCode(), pack,
                sources -> SceneLoader.neo(pack.effectBytes(effect), sources, as), file + " (" + effect.id() + ")");
    }

    private void startSceneLoad(int token, long seed, FxPackArchive pack, SceneLoad loader, Object source) {
        List<File> assetsRoots = assetsRootsGetter.get();
        InstanceSources sources = new InstanceSources(InstanceSources.withRootOf(currentFile, assetsRoots), pack, DIAGNOSTICS);
        async(token, source, () -> loader.load(sources), scene -> {
            if (scene.isEmpty()) {
                showError(L10N.t("plugin.photon.resourcemenu.fx.viewer.empty_scene"));
                return;
            }
            renderLoop.load(scene, seed, assetsRoots, pack, sources, token);
        });
    }

    private <T> void async(int token, Object source, Callable<T> task, Consumer<T> onLoaded) {
        new SwingWorker<T, Void>() {
            @Override
            protected T doInBackground() throws Exception {
                return task.call();
            }

            @Override
            protected void done() {
                if (token != loadToken) {
                    return;
                }
                try {
                    onLoaded.accept(get());
                } catch (Exception ex) {
                    failLoad(source, ex);
                }
            }
        }.execute();
    }

    private void failLoad(Object source, Exception ex) {
        Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
        if (cause instanceof SceneLoader.EditionMismatch mismatch) {
            PhotonLog.warn("FX viewer (" + mode.displayName() + ") skipped " + source + ": " + mismatch.getMessage());
            showError(mismatch.getMessage());
        } else {
            PhotonLog.error("Failed to load FX viewer for %s", source, ex);
            showError(failure(cause));
        }
    }

    private void showError(String message) {
        enter(State.ERROR);
        surface.showMessage(message);
    }

    private void showEmpty() {
        enter(State.EMPTY);
        info.reset();
        surface.showMessage(L10N.t("plugin.photon.resourcemenu.fx.viewer.select_a_file"));
    }

    private void enter(State next) {
        state = next;
        info.setTransportEnabled(next == State.PLAYING);
        if (next != State.LOADING) {
            info.showPlay(paused || next != State.PLAYING);
        }
    }

    private void onFrame() {
        RenderLoop.Snapshot snapshot = renderLoop.takeFrame(loadToken);
        if (snapshot == null) {
            return;
        }
        if (state == State.LOADING) {
            setPaused(false);
            enter(State.PLAYING);
            surface.showScene();
        }
        surface.showFrame(snapshot.image());
        info.update(snapshot, surface.gpuTimeMicros(), surface.gpuTimeApproximate());
    }

    private void showRenderFailure(int generation, Throwable cause) {
        if (generation != loadToken) {
            return;
        }
        if (cause instanceof GpuUnsupportedException && !(surface instanceof RenderCanvas)) {
            // this scene is beyond the GPU renderer, not the GPU itself: this viewer draws it with the CPU one
            PhotonLog.warn("FX viewer: %s; this viewer uses the CPU renderer", cause.getMessage());
            PreviewBackend.announce("CPU (Java2D): " + cause.getMessage());
            showWithCpu();
            return;
        }
        showError(failure(cause));
    }

    private void showMotion(int generation, PreviewMotionAdvice advice, PreviewMotion motion) {
        if (generation == loadToken) {
            motionBar.show(advice, motion);
        }
    }

    // The effect restarts on the picked path and plays, so the result is seen right away
    private void pickMotion(PreviewMotion motion) {
        if (state != State.PLAYING) {
            return;
        }
        renderLoop.setPreviewMotion(motion);
        setPaused(false);
        info.showPlay(false);
    }

    private void togglePlayPause() {
        if (state != State.PLAYING) {
            return;
        }
        setPaused(!paused);
        renderLoop.setPaused(paused);
        info.showPlay(paused);
    }

    // Ends the effect the way the game does when it is destroyed without force: emission stops, the timeline plays its
    // release section if it has one and the particles already born live out their lives. Resumes a paused preview so
    // the ending can be seen.
    private void stop() {
        if (state != State.PLAYING) {
            return;
        }
        if (paused) {
            setPaused(false);
            renderLoop.setPaused(false);
            info.showPlay(false);
        }
        renderLoop.windDown();
    }

    private void restart() {
        if (state != State.PLAYING) {
            return;
        }
        setPaused(true);
        renderLoop.restart();
        info.showPlay(true);
    }

    private void setPaused(boolean value) {
        paused = value;
        surface.setPaused(value);
    }

    private PreviewSurface cpuSurface() {
        return new RenderCanvas(camera, L10N.t("plugin.photon.resourcemenu.fx.viewer.select_a_file"));
    }

    // Puts next in place of the current surface, which is discarded. The displayed scene is not carried over: the
    // caller loads it again.
    private void install(PreviewSurface next) {
        PreviewSurface old = surface;
        if (old != null) {
            old.component().removeComponentListener(surfaceResized);
            remove(old.component());
            old.dispose();
        }
        surface = next;
        next.component().addComponentListener(surfaceResized);
        add(next.component(), BorderLayout.CENTER);
        revalidate();
        repaint();
    }

    // A Chromium page that fails may do better the next time (it did not come up, or it stopped): the viewer gets a new
    // page, once, before it gives Chromium up for the CPU. A page that had drawn before it failed starts the count again.
    private void chromiumFailed(String reason, boolean retryable) {
        if (!isDisplayable()) {
            // the page that failed was parked: nobody is looking, so no new page is opened now; the viewer opens one
            // (or uses the CPU, if Chromium has been given up) when it comes back
            if (!retryable) {
                PreviewBackend.disableChromium(reason);
            }
            parking.unpark();
            install(cpuSurface());
            return;
        }
        if (surface instanceof ChromiumSurface failing && failing.hasDrawn()) {
            chromiumRetries = 0;
        }
        if (retryable && chromiumRetries < MAX_CHROMIUM_RETRIES) {
            chromiumRetries++;
            PhotonLog.warn("FX viewer: %s; opening a new Chromium page", reason);
            PreviewSurface chromium = openChromium();
            if (chromium != null) {
                reloadWith(chromium);
                return;
            }
        }
        useCpu(reason);
    }

    private void useCpu(String reason) {
        PreviewBackend.disableChromium(reason);
        showWithCpu();
    }

    private void showWithCpu() {
        reloadWith(cpuSurface());
    }

    private void reloadWith(PreviewSurface next) {
        File file = currentFile;
        renderLoop.stop();
        install(next);
        currentFile = null;
        setSelectedFile(file);
    }

    // The parked page has not been needed for the time Parking allows: it is given up and the viewer goes back to the CPU
    // surface, which costs nothing, until it comes back.
    private void discardParked() {
        if (!isDisplayable() && !(surface instanceof RenderCanvas)) {
            install(cpuSurface());
        }
    }

    // Takes back the Chromium page parked when the viewer left, if it has not been given up.
    private boolean reuseParked() {
        return parking.unpark() && surface instanceof ChromiumSurface parked && parked.unpark();
    }

    // The Chromium check in progress when this viewer was created has finished: if it found Chromium good, the viewer,
    // which stayed on the CPU renderer in the meantime, switches to it.
    private void onBackendDecided() {
        if (surface instanceof RenderCanvas && isDisplayable()) {
            PreviewSurface chromium = openChromium();
            if (chromium != null) {
                reloadWith(chromium);
            }
        }
    }

    private PreviewSurface openChromium() {
        return PreviewBackend.openChromium(SwingUtilities.getWindowAncestor(this), camera,
                L10N.t("plugin.photon.resourcemenu.fx.viewer.select_a_file"), this::chromiumFailed, backendDecided);
    }

    private Component sideOf(JSplitPane split) {
        Component side = this;
        while (side != null && side.getParent() != split) {
            side = side.getParent();
        }
        return side;
    }

    private PreviewSettings workspaceSettings() {
        File workspace = FxPreviewAttacher.workspaceOf(assetsRootsGetter.get());
        if (workspace == null) {
            PhotonLog.warn("FX viewer: couldn't locate the workspace folder, so the viewer size won't be saved");
            return null;
        }
        return PreviewSettings.of(workspace);
    }

    private void toggleFullscreen() {
        if (SwingUtilities.getAncestorOfClass(JSplitPane.class, this) instanceof JSplitPane split) {
            PreviewSplit controller = PreviewSplit.of(split);
            controller.setMaximized(!controller.isMaximized(), sideOf(split));
            syncFullscreenState(controller);
        }
    }

    private void syncFullscreenState(PreviewSplit controller) {
        info.setFullscreen(controller.isMaximized());
        exitFullscreenAction.setEnabled(controller.isMaximized());
    }

    @Override
    public void addNotify() {
        super.addNotify();
        chromiumRetries = 0;
        if (SwingUtilities.getAncestorOfClass(JSplitPane.class, this) instanceof JSplitPane split) {
            PreviewSplit controller = PreviewSplit.of(split);
            controller.bind(this::workspaceSettings);
            info.setRestoreSizeAction(controller::restore);
            info.setFullscreenAction(this::toggleFullscreen);
            syncFullscreenState(controller);
        } else {
            info.setRestoreSizeAction(null);
            info.setFullscreenAction(null);
        }
        if (!reuseParked()) {
            PreviewSurface chromium = openChromium();
            if (chromium != null) {
                install(chromium);
            }
        }
        File file = detachedFile;
        detachedFile = null;
        if (file != null) {
            setSelectedFile(file);
        }
    }

    @Override
    public void removeNotify() {
        super.removeNotify();
        PreviewBackend.forget(backendDecided);
        loadToken++;
        renderLoop.stop();
        detachedFile = currentFile;
        currentFile = null;
        currentPack = null;
        if (surface instanceof ChromiumSurface chromium && chromium.park()) {
            parking.park();
        } else if (!(surface instanceof RenderCanvas)) {
            install(cpuSurface());
        }
        setPaused(false);
        showEmpty();
    }

    private enum State {EMPTY, LOADING, ERROR, PLAYING}

    @FunctionalInterface
    private interface SceneLoad {
        LoadedScene load(InstanceSources sources) throws Exception;
    }
}
