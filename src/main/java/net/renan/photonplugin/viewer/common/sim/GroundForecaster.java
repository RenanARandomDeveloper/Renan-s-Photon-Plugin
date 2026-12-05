package net.renan.photonplugin.viewer.common.sim;

import net.renan.photonplugin.viewer.common.render.ground.GroundForecast;

import java.util.function.Supplier;

public final class GroundForecaster {
    private static final long SLICE_NANOS = 6_000_000L;
    private final Supplier<GroundProbe> factory;
    private GroundForecast forecast;
    private GroundProbe probe;

    public GroundForecaster(Supplier<GroundProbe> factory) {
        this.factory = factory;
    }

    public void reset() {
        forecast = null;
        probe = null;
    }

    public boolean ready() {
        return forecast != null;
    }

    public GroundForecast predict() {
        if (forecast == null) {
            if (probe == null) {
                probe = create();
            }
            try {
                forecast = probe == null ? GroundForecast.NONE : probe.finish();
            } catch (RuntimeException e) {
                forecast = GroundForecast.NONE;
            }
        }
        return forecast;
    }

    public GroundForecast advance() {
        if (forecast != null) {
            return forecast;
        }
        if (probe == null) {
            probe = create();
            if (probe == null) {
                return forecast = GroundForecast.NONE;
            }
        }
        try {
            if (probe.step(SLICE_NANOS)) {
                forecast = probe.current();
                return forecast;
            }
            return probe.current();
        } catch (RuntimeException e) {
            return forecast = GroundForecast.NONE;
        }
    }

    private GroundProbe create() {
        try {
            return factory.get();
        } catch (RuntimeException e) {
            return null;
        }
    }
}
