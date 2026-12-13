package net.renan.photonplugin.viewer.neo.model.shape;

import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.neo.model.mesh.ObjMesh;

import java.util.Random;

public record CylinderShape(float radius, float radiusThickness, float arcDeg, ShapeArcSetting shapeArc)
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

        float y = random.nextFloat() - 0.5f;
        if (uv != null) {
            uv.set((float) (theta / (Math.PI * 2)), 0.5f - y, false);
        }

        outLocalPos.set((float) (r * Math.cos(theta)), y, (float) (r * Math.sin(theta))).mul(scale);

        outLocalVelocity.set((float) Math.cos(theta), 0f, (float) Math.sin(theta)).normalize(0.05f);
    }
}
