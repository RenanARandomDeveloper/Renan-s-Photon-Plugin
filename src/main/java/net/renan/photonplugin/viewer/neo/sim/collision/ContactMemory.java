package net.renan.photonplugin.viewer.neo.sim.collision;

import java.util.HashMap;
import java.util.Map;

public final class ContactMemory {
    private static final int PRUNE_MIN = 1024;

    private final Map<Long, Long> quietUntil = new HashMap<>();
    private int pruneAt = PRUNE_MIN;

    public boolean tryReport(long identity, long tick, int cooldown) {
        Long until = quietUntil.get(identity);
        if (until != null && tick < until) return false;
        quietUntil.put(identity, cooldown > 0 ? tick + cooldown : Long.MAX_VALUE);

        if (quietUntil.size() >= pruneAt) {
            quietUntil.values().removeIf(value -> value <= tick);
            pruneAt = Math.max(PRUNE_MIN, quietUntil.size() * 2);
        }
        return true;
    }

    public void clear() {
        quietUntil.clear();
        pruneAt = PRUNE_MIN;
    }

    int size() {
        return quietUntil.size();
    }
}
