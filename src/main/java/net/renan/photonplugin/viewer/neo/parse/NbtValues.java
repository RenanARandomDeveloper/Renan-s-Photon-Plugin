package net.renan.photonplugin.viewer.neo.parse;

import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.common.nbt.NbtTag;

public final class NbtValues {
    private NbtValues() {
    }

    // A list with fewer than three numbers gives the fallback vector.
    public static Vec3 parseVec3(NbtTag.ListTag list, float fx, float fy, float fz) {
        if (list.size() < 3) {
            return new Vec3(fx, fy, fz);
        }
        return new Vec3(numAt(list, 0, fx), numAt(list, 1, fy), numAt(list, 2, fz));
    }

    static float numAt(NbtTag.ListTag list, int index, float fallback) {
        if (index >= list.size()) {
            return fallback;
        }
        return switch (list.get(index)) {
            case NbtTag.FloatTag f -> f.value();
            case NbtTag.DoubleTag d -> (float) d.value();
            case NbtTag.IntTag i -> i.value();
            default -> fallback;
        };
    }
}
