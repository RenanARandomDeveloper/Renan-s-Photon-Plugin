package net.renan.photonplugin.viewer.neo.model.setting;

import net.renan.photonplugin.viewer.neo.model.number.NumberFunction;

import java.util.List;
import java.util.Random;
import java.util.function.DoubleSupplier;

// Photon's emission: a module toggle, a rate over time, an emission per distance travelled (Density: particles
// per block, Unity-style; Spacing: blocks between two emissions, the legacy behaviour old files are stamped with) and
// bursts at fractional times.
public final class EmissionSetting {
    // a burst interval below this would never finish a slice
    private static final float MIN_BURST_INTERVAL = 1e-4f;

    private final boolean enable;
    private final NumberFunction emissionRate;
    private final NumberFunction distanceRate;
    private final DistanceMode distanceMode;
    private final Mode mode;
    private final List<Burst> bursts;

    public EmissionSetting(boolean enable, NumberFunction emissionRate, NumberFunction distanceRate, DistanceMode distanceMode,
                           Mode mode, List<Burst> bursts) {
        this.enable = enable;
        this.emissionRate = emissionRate;
        this.distanceRate = distanceRate;
        this.distanceMode = distanceMode;
        this.mode = mode;
        this.bursts = bursts;
    }

    public EmissionSetting(NumberFunction emissionRate, NumberFunction distanceRate, Mode mode, List<Burst> bursts) {
        this(true, emissionRate, distanceRate, DistanceMode.SPACING, mode, bursts);
    }

    public EmissionSetting withRates(NumberFunction rate, NumberFunction distance) {
        return new EmissionSetting(enable, rate != null ? rate : emissionRate, distance != null ? distance : distanceRate,
                distanceMode, mode, bursts);
    }

    public EmissionSetting withEnable(boolean value) {
        return value == enable ? this : new EmissionSetting(value, emissionRate, distanceRate, distanceMode, mode, bursts);
    }

    public boolean enable() {
        return enable;
    }

    public int getEmissionCount(State state, Random random, DoubleSupplier lerp, double t, float ageStart,
                                float dt, float loopDuration, boolean looping) {
        if (!enable || dt <= 0f) {
            // a switched-off module also drops what the emitter travelled meanwhile
            state.accumulatedDistance = 0;
            return 0;
        }
        float ageEnd = ageStart + dt;
        double timeValue = Math.max(0.0, emissionRate.get(t, lerp));
        double distanceValue = Math.max(0.0, distanceRate.get(t, lerp));

        double acc = state.emissionRateAccum + timeValue * dt;
        int fromRate;
        if (mode == Mode.RANDOM) {
            int whole = (int) acc;
            double frac = acc - whole;
            acc -= whole;
            if (random.nextFloat() < frac) {
                whole += 1;
                acc -= 1;
            }
            state.emissionRateAccum = acc;
            fromRate = whole;
        } else {
            int number = (int) acc;
            state.emissionRateAccum = acc - number;
            fromRate = number;
        }
        return fromRate + distanceEmissions(state, distanceValue)
                + burstEmissions(random, t, lerp, ageStart, ageEnd, loopDuration, looping);
    }

    private int distanceEmissions(State state, double distanceValue) {
        if (distanceValue <= 0) {
            state.accumulatedDistance = 0;
            state.distanceRemainder = 0;
            return 0;
        }
        if (distanceMode == DistanceMode.SPACING) {
            int count = (int) (state.accumulatedDistance / distanceValue);
            if (count <= 0) {
                return 0;
            }
            state.accumulatedDistance -= count * distanceValue;
            return count;
        }
        // Density: the distance travelled this step earns `distanceValue` particles per block; the fraction carries over
        double credit = state.distanceRemainder + state.accumulatedDistance * distanceValue;
        int count = (int) credit;
        state.distanceRemainder = credit - count;
        state.accumulatedDistance = 0;
        return count;
    }

    private int burstEmissions(Random random, double fallbackT, DoubleSupplier lerp, float ageStart, float ageEnd,
                               float loopDuration, boolean looping) {
        if (bursts.isEmpty()) {
            return 0;
        }
        int duration = (int) loopDuration;
        boolean loopingWithDuration = looping && duration > 0;
        int number = 0;
        for (Burst burst : bursts) {
            if (loopingWithDuration) {
                // the age keeps growing while the effect repeats every `duration` ticks: look at it wrapped into one loop
                float sliceDt = Math.min(ageEnd - ageStart, duration);
                float loopedStart = ageStart % duration;
                float loopedEnd = loopedStart + sliceDt;
                number += burstTriggers(burst, random, duration, fallbackT, lerp, loopedStart, Math.min(loopedEnd, duration));
                if (loopedEnd > duration) {
                    number += burstTriggers(burst, random, duration, fallbackT, lerp, 0f, loopedEnd - duration);
                }
            } else {
                number += burstTriggers(burst, random, duration, fallbackT, lerp, ageStart, ageEnd);
            }
        }
        return number;
    }

    // Fires every trigger age (time + k * interval, k limited by cycles when > 0) inside [start, end); the probability and
    // the count are drawn again for each trigger
    private int burstTriggers(Burst burst, Random random, int duration, double fallbackT, DoubleSupplier lerp,
                              float start, float end) {
        if (end <= start) {
            return 0;
        }
        if (burst.cycles() == 1) {
            float triggerAge = burst.time();
            return triggerAge >= start && triggerAge < end ? singleTrigger(burst, random, duration, fallbackT, lerp, triggerAge) : 0;
        }
        float interval = Math.max(MIN_BURST_INTERVAL, burst.interval());
        int firstK = (int) Math.ceil((start - burst.time()) / (double) interval);
        if (firstK < 0) {
            firstK = 0;
        }
        int number = 0;
        for (int k = firstK; ; k++) {
            if (burst.cycles() > 0 && k >= burst.cycles()) {
                break;
            }
            float triggerAge = burst.time() + k * interval;
            if (triggerAge < start) {
                continue;
            }
            if (triggerAge >= end) {
                break;
            }
            number += singleTrigger(burst, random, duration, fallbackT, lerp, triggerAge);
        }
        return number;
    }

    private int singleTrigger(Burst burst, Random random, int duration, double fallbackT, DoubleSupplier lerp, float triggerAge) {
        if (random.nextFloat() >= burst.probability()) {
            return 0;
        }
        double triggerT = duration > 0 ? Math.max(0.0, Math.min(triggerAge / (double) duration, 1.0)) : fallbackT;
        return Math.max(0, (int) burst.count().get(triggerT, lerp));
    }

    public enum Mode {EXACTING, RANDOM}

    public enum DistanceMode {DENSITY, SPACING}

    public record Burst(float time, NumberFunction count, int cycles, float interval, float probability) {
    }

    public static final class State {
        public double emissionRateAccum;
        public double accumulatedDistance;
        public double distanceRemainder;
    }
}
