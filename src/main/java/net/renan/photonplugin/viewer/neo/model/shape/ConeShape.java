package net.renan.photonplugin.viewer.neo.model.shape;

import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.neo.model.mesh.ObjMesh;

import java.util.Random;

// emitFromVolume / length: Photon's "Volume" mode spawns along the cone's axis up to a flat top `length` high
public record ConeShape(float angleDeg, float radius, float radiusThickness, float arcDeg, ShapeArcSetting shapeArc,
                        boolean emitFromVolume, float length) implements EmitterShape {
    public ConeShape(float angleDeg, float radius, float radiusThickness, float arcDeg, ShapeArcSetting shapeArc) {
        this(angleDeg, radius, radiusThickness, arcDeg, shapeArc, false, 5f);
    }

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

        float tilt = (float) ((radius > 0 ? r / radius : 0) * Math.toRadians(angleDeg));
        Vec3 dir = new Vec3(0, 1, 0)
                .rotateAroundAxis(new Vec3(0, 0, -1), tilt)
                .rotateAroundAxis(new Vec3(0, -1, 0), (float) theta)
                .normalize();

        outLocalPos.set((float) (r * Math.cos(theta)), 0f, (float) (r * Math.sin(theta)));
        if (emitFromVolume && Float.isFinite(length) && length > 0f) {
            // up to the flat top, also along a tilted direction
            float travel = length * random.nextFloat() / Math.max(dir.y, 0.01f);
            outLocalPos.add(dir.x * travel, dir.y * travel, dir.z * travel);
        }
        outLocalPos.mul(scale);
        outLocalVelocity.set(dir).mul(0.05f);
    }
}
