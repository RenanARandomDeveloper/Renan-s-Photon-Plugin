package net.renan.photonplugin.viewer.neo.model.shape;

import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.neo.model.mesh.ObjMesh;

import java.util.Random;

// Photon's Hemisphere: the upper half (+Y) of a sphere, emitting radially
public record HemisphereShape(float radius, float radiusThickness, float arcDeg, ShapeArcSetting shapeArc)
        implements EmitterShape {
    @Override
    public void sample(Random random, Vec3 scale, EmissionContext context, ObjMesh mesh, Vec3 outLocalPos,
                       Vec3 outLocalVelocity) {
        sample(random, scale, context, mesh, outLocalPos, outLocalVelocity, null);
    }

    @Override
    public void sample(Random random, Vec3 scale, EmissionContext context, ObjMesh mesh, Vec3 outLocalPos,
                       Vec3 outLocalVelocity, ShapeUv uv) {
        float outer = radius;
        float inner = (1 - radiusThickness) * radius;
        double origin = (double) inner * inner * inner;
        double bound = (double) outer * outer * outer;
        double r = outer == inner ? outer : Math.cbrt(origin + random.nextDouble() * (bound - origin));

        double cosTheta = random.nextDouble();
        double sinTheta = Math.sqrt(Math.max(0.0, 1.0 - cosTheta * cosTheta));
        double phi = arcDeg * Math.PI * 2 * shapeArc.sampleArcFraction(random, context, arcDeg) / 360.0;
        if (uv != null) {
            uv.set((float) (phi / (Math.PI * 2)), (float) (1.0 - cosTheta), false);
        }

        outLocalPos.set(
                (float) (r * sinTheta * Math.cos(phi)),
                (float) (r * cosTheta),
                (float) (r * sinTheta * Math.sin(phi))
        ).mul(scale);

        if (outLocalPos.lengthSquared() > 1e-12f) {
            outLocalVelocity.set(outLocalPos).normalize(0.05f);
        } else {
            outLocalVelocity.set(0, 0, 0);
        }
    }
}
