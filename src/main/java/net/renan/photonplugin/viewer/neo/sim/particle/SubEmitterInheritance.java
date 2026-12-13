package net.renan.photonplugin.viewer.neo.sim.particle;

import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.neo.model.setting.SubEmitterDef;

/**
 * What a sub-emitter hands the particles it spawns, from the parent particle (Photon's "Particle" inherit
 * mode): the colour and size multiply the particle's own, the rotation adds to it, and the parent's remaining
 * lifetime scales the lifetime. Absent parts are null / negative.
 */
public record SubEmitterInheritance(Integer color, Vec3 size, Vec3 rotationRad, float lifetimeSecondsFactor) {
    public static SubEmitterInheritance from(SubEmitterDef def, int color, Vec3 size, Vec3 rotationRad,
                                             float remainingTicks) {
        boolean any = def.inheritColor() || def.inheritSize() || def.inheritRotation() || def.inheritLifetime();
        if (!any || !def.particleInherit()) {
            return null;
        }
        return new SubEmitterInheritance(def.inheritColor() ? Integer.valueOf(color) : null,
                def.inheritSize() ? size.copy() : null, def.inheritRotation() ? rotationRad.copy() : null,
                def.inheritLifetime() && remainingTicks >= 0f ? remainingTicks * 0.05f : -1f);
    }
}
