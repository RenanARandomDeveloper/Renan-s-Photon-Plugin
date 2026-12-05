package net.renan.photonplugin.viewer.neo.model.module;

import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.neo.model.number.NumberFunction;
import net.renan.photonplugin.viewer.neo.model.number.ValueSpace;
import net.renan.photonplugin.viewer.neo.model.setting.ParticleRendererSetting.RenderMode;
import net.renan.photonplugin.viewer.neo.sim.MemRandom;

public record RotationOverLifetime(boolean enable, NumberFunction yaw, NumberFunction pitch, NumberFunction roll,
                                   ValueSpace space, String customSpaceId) {
    public Vec3 getRotationDegrees(double t, MemRandom mem) {
        return new Vec3(
                (float) yaw.get(t, mem.of("rol-yaw")),
                (float) pitch.get(t, mem.of("rol-pitch")),
                (float) roll.get(t, mem.of("rol-roll")));
    }

    public boolean isLocal() {
        return space == null || space == ValueSpace.LOCAL;
    }

    public boolean spinsOwnAxes(RenderMode mode) {
        return isLocal() || mode == RenderMode.BILLBOARD || mode == RenderMode.VERTICAL_BILLBOARD
                || mode == RenderMode.STRETCHED_BILLBOARD;
    }
}
