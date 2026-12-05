package net.renan.photonplugin.viewer.forge.parse;

import net.renan.photonplugin.viewer.common.nbt.NbtTag;
import net.renan.photonplugin.viewer.common.nbt.NbtTag.CompoundTag;
import net.renan.photonplugin.viewer.forge.config.ForgeConfig.Range;
import net.renan.photonplugin.viewer.forge.config.ForgeConfig.Toggle;
import net.renan.photonplugin.viewer.forge.expr.FNum;
import net.renan.photonplugin.viewer.forge.expr.FNum.FNum3;

import java.util.List;

final class ForgeFields {
    private ForgeFields() {
    }

    static FNum fn(CompoundTag c, String key, FNum current) {
        return c.get(key) instanceof CompoundTag ct && !ct.entries().isEmpty() ? FNum.parse(ct, 0) : current;
    }

    static FNum3 fn3(CompoundTag c, String key, FNum3 current) {
        return c.get(key) instanceof CompoundTag ct && !ct.entries().isEmpty() ? FNum.parse3(ct, 0, 0, 0) : current;
    }

    static void range(CompoundTag c, String key, Range out) {
        NbtTag t = c.get(key);
        if (t instanceof CompoundTag rc) {
            if (ForgeNbt.isNumber(rc.get("a")) || ForgeNbt.isNumber(rc.get("b"))) {
                out.a = ForgeNbt.real(rc, "a", out.a);
                out.b = ForgeNbt.real(rc, "b", out.b);
            } else if (ForgeNbt.isNumber(rc.get("min")) || ForgeNbt.isNumber(rc.get("max"))) {
                out.a = ForgeNbt.real(rc, "min", out.a);
                out.b = ForgeNbt.real(rc, "max", out.b);
            } else if (ForgeNbt.isNumber(rc.get("x")) || ForgeNbt.isNumber(rc.get("y"))) {
                out.a = ForgeNbt.real(rc, "x", out.a);
                out.b = ForgeNbt.real(rc, "y", out.b);
            }
        } else {
            List<Float> v = ForgeNbt.floats(t);
            if (v.size() >= 2) {
                out.a = v.get(0);
                out.b = v.get(1);
            }
        }
    }

    static void toggle(CompoundTag c, Toggle out) {
        out.enable = ForgeNbt.bool(c, "enable", out.enable);
    }
}
