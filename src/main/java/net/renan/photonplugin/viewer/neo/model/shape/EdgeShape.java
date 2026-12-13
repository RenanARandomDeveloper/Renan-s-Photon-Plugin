package net.renan.photonplugin.viewer.neo.model.shape;

import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.neo.model.mesh.ObjMesh;

import java.util.Random;

// Photon's Edge: a line along X from -radius to +radius, emitting up (+Y). The arc is open, so a burst spread
// covers both end points
public record EdgeShape(float radius, ShapeArcSetting shapeArc) implements EmitterShape {
    @Override
    public void sample(Random random, Vec3 scale, EmissionContext context, ObjMesh mesh, Vec3 outLocalPos,
                       Vec3 outLocalVelocity) {
        sample(random, scale, context, mesh, outLocalPos, outLocalVelocity, null);
    }

    @Override
    public void sample(Random random, Vec3 scale, EmissionContext context, ObjMesh mesh, Vec3 outLocalPos,
                       Vec3 outLocalVelocity, ShapeUv uv) {
        double fraction = shapeArc.sampleArcFraction(random, context, 180f);
        if (uv != null) {
            uv.set((float) fraction, 0.5f, false);
        }
        outLocalPos.set((float) (radius * (2.0 * fraction - 1.0)), 0f, 0f).mul(scale);
        outLocalVelocity.set(0, 0.05f, 0);
    }
}
