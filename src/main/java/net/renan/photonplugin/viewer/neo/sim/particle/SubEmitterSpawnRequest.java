package net.renan.photonplugin.viewer.neo.sim.particle;

import net.renan.photonplugin.viewer.common.math.Quat;
import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.neo.model.setting.SubEmitterDef;

// fatherVelocity (blocks / tick) and fatherRemaining (ticks, -1 when it has no lifetime) are the parent's values at
// the moment of the event; follow is the parent particle a Birth sub-emitter with Follow Parent stays attached to
public record SubEmitterSpawnRequest(String fxId, Vec3 worldPosition, SubEmitterDef def, float fatherAge,
                                     float fatherLifetime, int fatherColor, Vec3 fatherSize,
                                     Vec3 fatherRotationRad, Quat rootRotation, Vec3 fatherVelocity,
                                     float fatherRemaining, ParticleState follow) {

    public SubEmitterSpawnRequest(String fxId, Vec3 worldPosition, SubEmitterDef def, float fatherAge,
                                  float fatherLifetime, int fatherColor, Vec3 fatherSize, Vec3 fatherRotationRad,
                                  Quat rootRotation) {
        this(fxId, worldPosition, def, fatherAge, fatherLifetime, fatherColor, fatherSize, fatherRotationRad,
                rootRotation, new Vec3(), -1f, null);
    }

    public SubEmitterSpawnRequest(String fxId, Vec3 worldPosition, SubEmitterDef def, float fatherAge,
                                  float fatherLifetime, int fatherColor, Vec3 fatherSize, Vec3 fatherRotationRad) {
        this(fxId, worldPosition, def, fatherAge, fatherLifetime, fatherColor, fatherSize, fatherRotationRad, null);
    }

    public SubEmitterSpawnRequest withPosition(Vec3 position) {
        return new SubEmitterSpawnRequest(fxId, position, def, fatherAge, fatherLifetime, fatherColor, fatherSize,
                fatherRotationRad, rootRotation, fatherVelocity, fatherRemaining, follow);
    }
}
