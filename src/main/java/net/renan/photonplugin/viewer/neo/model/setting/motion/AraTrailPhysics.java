package net.renan.photonplugin.viewer.neo.model.setting.motion;

import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.neo.model.number.ValueSpace;

public record AraTrailPhysics(boolean enable, float warmup, Vec3 gravity, ValueSpace gravitySpace,
                              String gravityCustomSpaceId, float inertia, float velocitySmoothing, float damping) {
    public static final AraTrailPhysics DEFAULT = new AraTrailPhysics(false, 0, new Vec3(0, 0, 0), ValueSpace.WORLD,
            "", 0, 0.75f, 0.75f);
}
