package net.renan.photonplugin.viewer.neo.model.skin;

import net.renan.photonplugin.viewer.common.math.Mat4;
import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.neo.model.mesh.ObjMesh;

import java.util.ArrayList;
import java.util.List;

public final class SkinDeformer {
    private final Skeleton skeleton;
    private final float[] trs;
    private final Mat4[] skinMatrices;

    public SkinDeformer(Skeleton skeleton) {
        this.skeleton = skeleton;
        int joints = skeleton.jointCount();
        this.trs = new float[joints * Skeleton.FLOATS_PER_TRS];
        this.skinMatrices = new Mat4[joints];
    }

    // Samples the clip over the rest pose and works out each joint's skin matrix (world transform times inverse bind).
    // Joints come after their parents, so one pass is enough.
    public void pose(AnimationClip clip, float time) {
        System.arraycopy(skeleton.restTrs(), 0, trs, 0, trs.length);
        if (clip != null) {
            clip.sample(time, trs);
        }
        int joints = skeleton.jointCount();
        Mat4[] world = new Mat4[joints];
        for (int joint = 0; joint < joints; joint++) {
            Mat4 local = Skeleton.localFromTrs(trs, joint * Skeleton.FLOATS_PER_TRS);
            int parent = skeleton.parent(joint);
            world[joint] = parent >= 0 ? world[parent].multiply(local) : local;
            skinMatrices[joint] = world[joint].multiply(skeleton.inverseBind(joint));
        }
    }

    public List<ObjMesh.Triangle> deform(List<SkinnedModel.Triangle> rest) {
        List<ObjMesh.Triangle> out = new ArrayList<>(rest.size());
        for (SkinnedModel.Triangle triangle : rest) {
            out.add(new ObjMesh.Triangle(deformVertex(triangle.a()), deformVertex(triangle.b()),
                    deformVertex(triangle.c()), null, 1f, triangle.submesh()));
        }
        return out;
    }

    // Linear blend skinning: the position and the normal are blended with the weights of the joints; a vertex with no
    // weight stays where it is.
    private ObjMesh.Vertex deformVertex(SkinnedModel.Vertex vertex) {
        int[] joints = vertex.joints();
        float[] weights = vertex.weights();
        float totalWeight = 0;
        for (float weight : weights) {
            totalWeight += weight;
        }
        if (totalWeight <= 0f) {
            return new ObjMesh.Vertex(vertex.position(), vertex.u(), vertex.v(), vertex.normal());
        }
        Vec3 outPos = new Vec3(0, 0, 0);
        Vec3 outNormal = new Vec3(0, 0, 0);
        for (int i = 0; i < joints.length; i++) {
            float weight = weights[i];
            if (weight == 0f) {
                continue;
            }
            int joint = joints[i];
            if (joint < 0 || joint >= skinMatrices.length) {
                continue;
            }
            Mat4 m = skinMatrices[joint];
            outPos.add(m.transformPosition(vertex.position()).mul(weight));
            outNormal.add(m.transformDirection(vertex.normal()).mul(weight));
        }
        Vec3 normal = outNormal.lengthSquared() > 1.0e-12f ? outNormal.normalize() : vertex.normal();
        return new ObjMesh.Vertex(outPos, vertex.u(), vertex.v(), normal);
    }
}
