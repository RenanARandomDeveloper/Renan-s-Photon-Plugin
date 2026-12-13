package net.renan.photonplugin.viewer.neo.model.shape;

import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.neo.model.mesh.ObjMesh;

import java.util.Random;

public record SphereShape(float radius, float radiusThickness, float arcDeg, ShapeArcSetting shapeArc)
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
        double origin = Math.pow(inner, 3);
        double bound = Math.pow(outer, 3);
        double r = outer == inner ? outer : Math.cbrt(origin + random.nextDouble() * (bound - origin));

        double cosTheta = 2 * random.nextDouble() - 1;
        double theta = Math.acos(cosTheta);
        double phi = arcDeg * Math.PI * 2 * shapeArc.sampleArcFraction(random, context, arcDeg) / 360.0;
        if (uv != null) {
            uv.set((float) (phi / (Math.PI * 2)), (float) (0.5 - 0.5 * cosTheta), false);
        }

        outLocalPos.set(
                (float) (r * Math.sin(theta) * Math.cos(phi)),
                (float) (r * Math.cos(theta)),
                (float) (r * Math.sin(theta) * Math.sin(phi))
        ).mul(scale);

        if (outLocalPos.lengthSquared() > 1e-12f) {
            outLocalVelocity.set(outLocalPos).normalize(0.05f);
        } else {
            outLocalVelocity.set(0, 0, 0);
        }
    }
}
