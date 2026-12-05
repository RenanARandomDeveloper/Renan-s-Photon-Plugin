package net.renan.photonplugin.viewer.neo.sim.particle;

import net.renan.photonplugin.viewer.common.math.Quat;
import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.neo.model.setting.SubEmitterDef;

public record SubEmitterSpawnRequest(String fxId, Vec3 worldPosition, SubEmitterDef def, float fatherAge,
                                     float fatherLifetime, int fatherColor, Vec3 fatherSize,
                                     Vec3 fatherRotationRad, Quat rootRotation) {

    public SubEmitterSpawnRequest(String fxId, Vec3 worldPosition, SubEmitterDef def, float fatherAge,
                                  float fatherLifetime, int fatherColor, Vec3 fatherSize, Vec3 fatherRotationRad) {
        this(fxId, worldPosition, def, fatherAge, fatherLifetime, fatherColor, fatherSize, fatherRotationRad, null);
    }
}
