package net.renan.photonplugin.viewer.common.sim;

import net.renan.photonplugin.viewer.common.render.Java2DFxRenderer;
import net.renan.photonplugin.viewer.common.render.PreviewCamera;
import net.renan.photonplugin.viewer.common.render.ground.GroundForecast;

import java.awt.*;

public interface PreviewSimulation {
    float MAX_SEEK_TICKS = 24_000f;

    static float clampSeek(float ticks) {
        return ticks > 0f ? Math.min(ticks, MAX_SEEK_TICKS) : 0f;
    }

    void tick(float ticks);

    void restart();

    // Ends the effect the way the game does when it is stopped: nothing new starts and what shows finishes on its own.
    // The default does nothing, for simulations that cannot be stopped that way.
    default void windDown() {
    }

    void simulateTo(float targetTicks);

    long seed();

    void setSeed(long seed);

    float playbackTime();

    int particleCount();

    default GroundForecast predictGround() {
        return GroundForecast.NONE;
    }

    default boolean groundForecastReady() {
        return true;
    }

    default void advanceGroundForecast() {
    }

    void render(Java2DFxRenderer renderer, Graphics2D g2, int width, int height, PreviewCamera camera);
}
