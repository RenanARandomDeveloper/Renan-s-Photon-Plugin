package net.renan.photonplugin.viewer.neo.model.shape;

import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.neo.model.mesh.ObjMesh;
import net.renan.photonplugin.viewer.neo.model.scene.ModelSource;

import java.util.Random;

public interface EmitterShape {
    void sample(Random random, Vec3 scale, EmissionContext context, ObjMesh mesh, Vec3 outLocalPos,
                Vec3 outLocalVelocity);

    // Same, and when uv is not null the shape also says where on itself the sample landed (a texture coordinate, as
    // Photon's shape texture mask reads it). The draws and the result are the same with or without uv.
    default void sample(Random random, Vec3 scale, EmissionContext context, ObjMesh mesh, Vec3 outLocalPos,
                        Vec3 outLocalVelocity, ShapeUv uv) {
        sample(random, scale, context, mesh, outLocalPos, outLocalVelocity);
    }

    default ModelSource meshSourceIfAny() {
        return null;
    }

    // emitterAge is the fractional age in ticks (Photon reads the float age for Loop / PingPong arcs)
    record EmissionContext(double emitterT, int emitterAgeTicks, int batchIndex, int batchCount, float emitterAge) {
        public EmissionContext(double emitterT, int emitterAgeTicks, int batchIndex, int batchCount) {
            this(emitterT, emitterAgeTicks, batchIndex, batchCount, emitterAgeTicks);
        }
    }
}
