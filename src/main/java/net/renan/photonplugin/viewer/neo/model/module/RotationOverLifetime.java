package net.renan.photonplugin.viewer.neo.model.module;

import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.neo.model.number.NumberFunction;
import net.renan.photonplugin.viewer.neo.model.number.ValueSpace;
import net.renan.photonplugin.viewer.neo.model.setting.ParticleRendererSetting.RenderMode;
import net.renan.photonplugin.viewer.neo.sim.MemRandom;

// ANGULAR_VELOCITY (the default) integrates the values as degrees per second each step; ABSOLUTE_ANGLE, stamped on
// older effects, takes them as the angle itself at the particle's lifetime
public record RotationOverLifetime(boolean enable, NumberFunction yaw, NumberFunction pitch, NumberFunction roll,
                                   ValueSpace space, String customSpaceId, Mode mode) {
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

    public enum Mode {
        ANGULAR_VELOCITY, ABSOLUTE_ANGLE;

        public static Mode parse(String name) {
            return "AbsoluteAngle".equals(name) ? ABSOLUTE_ANGLE : ANGULAR_VELOCITY;
        }
    }
}
