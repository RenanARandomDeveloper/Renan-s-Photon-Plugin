package net.renan.photonplugin.viewer.neo.model.shape;

import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.neo.model.mesh.ObjMesh;
import net.renan.photonplugin.viewer.neo.model.scene.ModelSource;

import java.util.Random;

public interface EmitterShape {
    void sample(Random random, Vec3 scale, EmissionContext context, ObjMesh mesh, Vec3 outLocalPos,
                Vec3 outLocalVelocity);

    default ModelSource meshSourceIfAny() {
        return null;
    }

    record EmissionContext(double emitterT, int emitterAgeTicks, int batchIndex, int batchCount) {
    }
}
