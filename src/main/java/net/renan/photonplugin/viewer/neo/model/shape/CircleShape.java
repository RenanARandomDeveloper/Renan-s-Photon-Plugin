package net.renan.photonplugin.viewer.neo.model.shape;

import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.neo.model.mesh.ObjMesh;

import java.util.Random;

public record CircleShape(float radius, float radiusThickness, float arcDeg, ShapeArcSetting shapeArc)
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
        double origin = (double) inner * inner;
        double bound = (double) outer * outer;
        double r = outer == inner ? outer : Math.sqrt(origin + random.nextDouble() * (bound - origin));

        double theta = arcDeg * Math.PI * 2 * shapeArc.sampleArcFraction(random, context, arcDeg) / 360.0;

        if (uv != null) {
            float bx = (float) (r * Math.cos(theta));
            float bz = (float) (r * Math.sin(theta));
            uv.set(radius > 1e-6f ? 0.5f + 0.5f * (bx / radius) : 0.5f,
                    radius > 1e-6f ? 0.5f + 0.5f * (bz / radius) : 0.5f, false);
        }

        outLocalPos.set((float) (r * Math.cos(theta)), 0f, (float) (r * Math.sin(theta))).mul(scale);

        if (outLocalPos.lengthSquared() > 1e-12f) {
            outLocalVelocity.set(outLocalPos).normalize(0.05f);
        } else {
            outLocalVelocity.set(0, 0, 0);
        }
    }
}
