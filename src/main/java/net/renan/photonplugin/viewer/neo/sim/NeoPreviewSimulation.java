package net.renan.photonplugin.viewer.neo.sim;

import net.renan.photonplugin.viewer.common.render.Java2DFxRenderer;
import net.renan.photonplugin.viewer.common.render.PreviewCamera;
import net.renan.photonplugin.viewer.common.render.ground.GroundForecast;
import net.renan.photonplugin.viewer.common.sim.GroundForecaster;
import net.renan.photonplugin.viewer.common.sim.GroundProbe;
import net.renan.photonplugin.viewer.common.sim.PreviewSimulation;
import net.renan.photonplugin.viewer.neo.render.NeoItemGatherer;

import java.awt.*;

public final class NeoPreviewSimulation implements PreviewSimulation {
    private final FxSceneSimulation simulation;
    private final NeoItemGatherer gatherer;
    private final GroundForecaster ground = new GroundForecaster(this::newProbe);

    public NeoPreviewSimulation(FxSceneSimulation simulation, NeoItemGatherer gatherer) {
        this.simulation = simulation;
        this.gatherer = gatherer;
    }

    @Override
    public void tick(float ticks) {
        simulation.tick(ticks);
    }

    @Override
    public void restart() {
        simulation.restart();
    }

    @Override
    public void windDown() {
        simulation.windDown();
    }

    @Override
    public void simulateTo(float targetTicks) {
        simulation.simulateTo(targetTicks);
    }

    @Override
    public long seed() {
        return simulation.seed();
    }

    @Override
    public void setSeed(long seed) {
        simulation.setSeed(seed);
        ground.reset();
    }

    @Override
    public float playbackTime() {
        return simulation.playbackTime();
    }

    @Override
    public int particleCount() {
        int count = 0;
        for (var pe : simulation.particleEmitters()) {
            count += pe.particles().size();
        }
        return count;
    }

    private GroundProbe newProbe() {
        FxSceneSimulation copy = simulation.probeCopy();
        PreviewCamera probeCamera = new PreviewCamera();
        // the probe advances whole ticks and measures the latest one (partial 1), with no frame to interpolate
        return new GroundProbe(() -> copy.tick(1f), copy::isFinished, () -> gatherer.gather(copy, probeCamera, 1f));
    }

    @Override
    public GroundForecast predictGround() {
        return ground.predict();
    }

    @Override
    public boolean groundForecastReady() {
        return ground.ready();
    }

    @Override
    public void advanceGroundForecast() {
        ground.advance();
    }

    @Override
    public void render(Java2DFxRenderer renderer, Graphics2D g2, int width, int height, PreviewCamera camera) {
        simulation.frame();
        var items = gatherer.gather(simulation, camera);
        renderer.setLighting(simulation.collectLighting());
        renderer.setGroundForecast(ground.advance());
        renderer.renderItems(g2, width, height, items, camera);
    }
}
