package net.renan.photonplugin.viewer.neo.model.shape;

import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.neo.model.mesh.MeshSampler;
import net.renan.photonplugin.viewer.neo.model.mesh.ObjMesh;
import net.renan.photonplugin.viewer.neo.model.scene.ModelSource;

import java.util.Random;

// Mesh emission. useNormals (Photon 2.2.12's default; old files are stamped false by the data fixer) sends particles
// along the surface normal and normalOffset lifts them off it. spawnMode picks points in order along the mesh instead
// of at random. A texture mask reads the model's first UV set (a later set reads the corner at 0,0, as Photon does for
// a mesh without it). singleMaterial restricts emission to one submesh, the materialIndex-th (clamped), as Photon does:
// a submesh is a glTF primitive in file order, an OBJ or JSON model has just one and so emits whole, and so does a
// glTF with a single primitive. Not previewed: vertex colours tinting the particles.
public final class MeshShape implements EmitterShape {
    private final Type type;
    private final ModelSource modelSource;
    private final ShapeArcSetting spawnMode;
    private final boolean useNormals;
    private final float normalOffset;
    private final boolean singleMaterial;
    private final int materialIndex;
    private ObjMesh cachedMesh;
    private int cachedSubmesh = -2;
    private MeshSampler cachedSampler = MeshSampler.EMPTY;

    public MeshShape(Type type, ModelSource modelSource) {
        this(type, modelSource, null, false, 0f);
    }

    public MeshShape(Type type, ModelSource modelSource, ShapeArcSetting spawnMode, boolean useNormals,
                     float normalOffset) {
        this(type, modelSource, spawnMode, useNormals, normalOffset, false, 0);
    }

    public MeshShape(Type type, ModelSource modelSource, ShapeArcSetting spawnMode, boolean useNormals,
                     float normalOffset, boolean singleMaterial, int materialIndex) {
        this.singleMaterial = singleMaterial;
        this.materialIndex = materialIndex;
        this.type = type;
        this.modelSource = modelSource;
        this.spawnMode = spawnMode;
        this.useNormals = useNormals;
        this.normalOffset = Float.isFinite(normalOffset) ? normalOffset : 0f;
    }

    // A mesh normal under the non-uniform scale: the inverse transpose, which keeps it off the surface. The cofactors
    // are the inverse up to the determinant, so a zero scale does not divide
    private static Vec3 scaledNormal(Vec3 normal, Vec3 scale) {
        if (normal.lengthSquared() <= 1e-12f) {
            return new Vec3(0, 1, 0);
        }
        Vec3 unit = new Vec3(normal).normalize();
        float det = scale.x * scale.y * scale.z;
        Vec3 scaled = new Vec3(unit.x * scale.y * scale.z, unit.y * scale.x * scale.z, unit.z * scale.x * scale.y);
        if (det < 0) {
            scaled.mul(-1f);
        }
        return scaled.lengthSquared() > 1e-12f ? scaled.normalize() : unit;
    }

    // `endpoints`: a burst spread lands on the first and last; anything else gives each the same share
    private static int pickIndex(float fraction, int count, boolean endpoints) {
        if (count <= 1) {
            return 0;
        }
        int idx = endpoints ? Math.round(fraction * (count - 1)) : (int) (fraction * count);
        return Math.max(0, Math.min(count - 1, idx));
    }

    @Override
    public ModelSource meshSourceIfAny() {
        return modelSource;
    }

    @Override
    public void sample(Random random, Vec3 scale, EmissionContext context, ObjMesh mesh, Vec3 outLocalPos,
                       Vec3 outLocalVelocity) {
        sample(random, scale, context, mesh, outLocalPos, outLocalVelocity, null);
    }

    @Override
    public void sample(Random random, Vec3 scale, EmissionContext context, ObjMesh mesh, Vec3 outLocalPos,
                       Vec3 outLocalVelocity, ShapeUv uv) {
        int submesh = submeshOf(mesh);
        if (mesh != cachedMesh || submesh != cachedSubmesh) {
            cachedMesh = mesh;
            cachedSubmesh = submesh;
            cachedSampler = MeshSampler.of(mesh, submesh);
        }
        boolean ordered = spawnMode != null && spawnMode.isOrdered();
        boolean burst = spawnMode != null && spawnMode.isBurstSpread();
        float fraction;
        if (spawnMode != null) {
            double raw = spawnMode.sampleArcFraction(random, context, 180f);
            fraction = Double.isFinite(raw) ? (float) Math.max(0.0, Math.min(1.0, raw)) : 0f;
        } else {
            fraction = random.nextFloat();
        }

        Vec3 point = null;
        Vec3 normal = null;
        float texU = 0f;
        float texV = 0f;
        boolean wantNormal = useNormals || normalOffset != 0f;
        switch (type) {
            case VERTEX -> {
                int count = cachedSampler.vertexCount();
                if (count > 0) {
                    point = cachedSampler.vertex(pickIndex(fraction, count, burst));
                    normal = wantNormal ? cachedSampler.normalAt(point) : null;
                    float[] at = cachedSampler.uvAt(point);
                    texU = at[0];
                    texV = at[1];
                }
            }
            case EDGE -> {
                MeshSampler.Edge edge;
                float along;
                if (ordered) {
                    MeshSampler.EdgePoint hit = cachedSampler.edgeAt(fraction);
                    edge = hit == null ? null : hit.edge();
                    along = hit == null ? 0f : hit.along();
                } else {
                    edge = cachedSampler.randomEdge(fraction);
                    along = random.nextFloat();
                }
                if (edge != null) {
                    point = new Vec3(edge.b()).sub(edge.a()).mul(along).add(edge.a());
                    float[] ua = cachedSampler.uvAt(edge.a());
                    float[] ub = cachedSampler.uvAt(edge.b());
                    texU = ua[0] * (1f - along) + ub[0] * along;
                    texV = ua[1] * (1f - along) + ub[1] * along;
                    if (wantNormal) {
                        normal = cachedSampler.normalAt(edge.a()).mul(1f - along)
                                .add(cachedSampler.normalAt(edge.b()).mul(along));
                    }
                }
            }
            case TRIANGLE -> {
                MeshSampler.Triangle tri = cachedSampler.randomTriangle(fraction);
                if (tri != null) {
                    float sqrtR = (float) Math.sqrt(random.nextFloat());
                    float a = 1 - sqrtR;
                    float r2 = random.nextFloat();
                    float b = sqrtR * (1 - r2);
                    float c = sqrtR * r2;
                    if (tri.uv() != null) {
                        texU = a * tri.uv()[0] + b * tri.uv()[2] + c * tri.uv()[4];
                        texV = a * tri.uv()[1] + b * tri.uv()[3] + c * tri.uv()[5];
                    }
                    point = new Vec3(
                            a * tri.a().x + b * tri.b().x + c * tri.c().x,
                            a * tri.a().y + b * tri.b().y + c * tri.c().y,
                            a * tri.a().z + b * tri.b().z + c * tri.c().z);
                    if (wantNormal) {
                        normal = tri.na() == null ? new Vec3(0, 1, 0) : new Vec3(
                                a * tri.na().x + b * tri.nb().x + c * tri.nc().x,
                                a * tri.na().y + b * tri.nb().y + c * tri.nc().y,
                                a * tri.na().z + b * tri.nb().z + c * tri.nc().z);
                    }
                }
            }
        }
        if (point == null) {
            outLocalPos.set(0, 0, 0);
            outLocalVelocity.set(0, 0, 0);
            return;
        }
        if (normal != null) {
            normal = scaledNormal(normal, scale);
        }
        if (uv != null) {
            if (uv.channel <= 0) {
                uv.set(texU, texV, true);
            } else {
                uv.set(0f, 0f, true);
            }
        }
        outLocalPos.set(point).mul(scale);
        if (normalOffset != 0f && normal != null) {
            outLocalPos.add(normal.x * normalOffset, normal.y * normalOffset, normal.z * normalOffset);
        }
        if (useNormals && normal != null) {
            outLocalVelocity.set(normal).mul(0.05f);
        } else {
            outLocalVelocity.set(0, 0, 0);
        }
    }

    // The submesh to emit from, or -1 for the whole model: only with singleMaterial on a model of several submeshes
    private int submeshOf(ObjMesh mesh) {
        if (!singleMaterial || mesh.submeshCount() <= 1) {
            return -1;
        }
        return Math.max(0, Math.min(materialIndex, mesh.submeshCount() - 1));
    }

    public enum Type {VERTEX, EDGE, TRIANGLE}
}
