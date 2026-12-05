package net.renan.photonplugin.viewer.neo.model.shape;

import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.neo.model.mesh.ObjMesh;

import java.util.Random;

public record ConeShape(float angleDeg, float radius, float radiusThickness, float arcDeg, ShapeArcSetting shapeArc)
        implements EmitterShape {
    @Override
    public void sample(Random random, Vec3 scale, EmissionContext context, ObjMesh mesh, Vec3 outLocalPos,
                       Vec3 outLocalVelocity) {
        float outer = radius;
        float inner = (1 - radiusThickness) * radius;
        double origin = (double) inner * inner;
        double bound = (double) outer * outer;
        double r = outer == inner ? outer : Math.sqrt(origin + random.nextDouble() * (bound - origin));

        double theta = arcDeg * Math.PI * 2 * shapeArc.sampleArcFraction(random, context) / 360.0;

        outLocalPos.set((float) (r * Math.cos(theta)), 0f, (float) (r * Math.sin(theta))).mul(scale);

        float tilt = (float) ((radius > 0 ? r / radius : 0) * Math.toRadians(angleDeg));
        outLocalVelocity.set(0, 1, 0)
                .rotateAroundAxis(new Vec3(0, 0, -1), tilt)
                .rotateAroundAxis(new Vec3(0, -1, 0), (float) theta)
                .normalize(0.05f);
    }
}
