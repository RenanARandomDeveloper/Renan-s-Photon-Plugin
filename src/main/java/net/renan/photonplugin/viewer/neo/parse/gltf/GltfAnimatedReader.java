package net.renan.photonplugin.viewer.neo.parse.gltf;

import net.renan.photonplugin.viewer.common.json.MinimalJsonParser;
import net.renan.photonplugin.viewer.common.math.Mat4;
import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.neo.model.skin.AnimationClip;
import net.renan.photonplugin.viewer.neo.model.skin.SkinnedModel;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

final class GltfAnimatedReader {
    private final GltfDocument doc;
    private final boolean flipV;
    private final List<SkinnedModel.Triangle> skinnedTriangles = new ArrayList<>();
    // one submesh index per primitive in node order, even for one that adds nothing (as Photon does)
    private int submesh;
    private GltfRig rig;

    GltfAnimatedReader(GltfDocument doc, boolean flipV) {
        this.doc = doc;
        this.flipV = flipV;
    }

    private static SkinnedModel.Vertex withSkinnedNormal(SkinnedModel.Vertex v, Vec3 normal) {
        return new SkinnedModel.Vertex(v.position(), normal, v.u(), v.v(), v.joints(), v.weights());
    }

    SkinnedModel read() {
        List<Object> nodes = doc.list("nodes");
        rig = GltfRig.build(doc, nodes);
        if (rig.skeleton == null) {
            return new SkinnedModel(List.of(), null, List.of());
        }

        List<Integer> roots = doc.sceneRoots();
        if (roots.isEmpty()) {
            for (int i = 0; i < nodes.size(); i++) {
                if (rig.nodeParent[i] < 0) {
                    roots.add(i);
                }
            }
        }
        for (int nodeIndex : roots) {
            visitNodeAnimated(nodes, nodeIndex, Mat4.identity(), 0);
        }

        List<AnimationClip> clips = GltfClips.read(doc, rig.nodeToSkeletonSlot);
        return new SkinnedModel(skinnedTriangles, rig.skeleton, clips);
    }

    private void visitNodeAnimated(List<Object> nodes, int index, Mat4 world, int depth) {
        if (depth > GltfDocument.MAX_NODE_DEPTH || index < 0 || index >= nodes.size()) {
            return;
        }
        Map<String, Object> node = MinimalJsonParser.asMap(nodes.get(index));
        Mat4 childWorld = world.multiply(GltfMath.localTransform(node));
        if (node.containsKey("mesh")) {
            Integer skinIndex = rig.nodeSkin.get(index);
            int rigidSlot = rig.rigidSlotOfNode.getOrDefault(index, -1);

            boolean posed = skinIndex != null || rigidSlot >= 0;
            readMeshAnimated((int) MinimalJsonParser.asDouble(node.get("mesh"), -1),
                    posed ? Mat4.identity() : childWorld, skinIndex, rigidSlot);
        }
        for (Object child : MinimalJsonParser.asList(node.get("children"))) {
            visitNodeAnimated(nodes, (int) MinimalJsonParser.asDouble(child, -1), childWorld, depth + 1);
        }
    }

    private void readMeshAnimated(int meshIndex, Mat4 world, Integer skinIndex, int rigidSlot) {
        List<Object> meshes = doc.list("meshes");
        if (meshIndex < 0 || meshIndex >= meshes.size()) {
            return;
        }
        Map<String, Object> mesh = MinimalJsonParser.asMap(meshes.get(meshIndex));
        int[] slots = skinIndex != null ? rig.skinJointSlots.get(skinIndex) : null;
        for (Object primitiveObj : MinimalJsonParser.asList(mesh.get("primitives"))) {
            try {
                readPrimitiveAnimated(MinimalJsonParser.asMap(primitiveObj), world, slots, rigidSlot);
            } finally {
                submesh++;
            }
        }
    }

    private void readPrimitiveAnimated(Map<String, Object> primitive, Mat4 world, int[] jointSlots, int rigidSlot) {
        GltfDocument.Primitive data = doc.primitive(primitive, jointSlots != null);
        if (data == null) {
            return;
        }
        int vertexCount = data.vertexCount();
        float[] positions = data.positions();
        float[] normals = data.normals();
        float[] uvs = data.uvs();
        float[] joints = data.joints();
        float[] weights = data.weights();
        int[] indices = data.indices();

        for (int i = 0; i + 2 < indices.length; i += 3) {
            SkinnedModel.Vertex[] corner = new SkinnedModel.Vertex[3];
            boolean ok = true;
            for (int k = 0; k < 3 && ok; k++) {
                ok = fillSkinnedCorner(corner, k, indices[i + k], vertexCount, positions, normals, uvs, joints,
                        weights, jointSlots, world, rigidSlot);
            }
            if (!ok) {
                continue;
            }
            if (normals == null) {
                Vec3 faceNormal = GltfMath.faceNormal(corner[0].position(), corner[1].position(), corner[2].position());
                corner[0] = withSkinnedNormal(corner[0], faceNormal);
                corner[1] = withSkinnedNormal(corner[1], faceNormal);
                corner[2] = withSkinnedNormal(corner[2], faceNormal);
            }
            skinnedTriangles.add(new SkinnedModel.Triangle(corner[0], corner[1], corner[2], submesh));
        }
    }

    private boolean fillSkinnedCorner(SkinnedModel.Vertex[] corner, int slot, int vertex, int vertexCount,
                                      float[] positions, float[] normals, float[] uvs, float[] joints,
                                      float[] weights, int[] jointSlots, Mat4 world, int rigidSlot) {
        if (vertex < 0 || vertex >= vertexCount) {
            return false;
        }
        Vec3 localPos = new Vec3(positions[vertex * 3], positions[vertex * 3 + 1], positions[vertex * 3 + 2]);
        Vec3 localNormal = normals != null
                ? new Vec3(normals[vertex * 3], normals[vertex * 3 + 1], normals[vertex * 3 + 2])
                : Vec3.zero();
        float u = uvs == null ? 0f : uvs[vertex * 2];
        float v = uvs == null ? 0f : uvs[vertex * 2 + 1];

        int[] outJoints = new int[4];
        float[] outWeights = new float[4];
        if (jointSlots != null && joints != null && weights != null) {
            for (int c = 0; c < 4; c++) {
                int raw = Math.round(joints[vertex * 4 + c]);
                outJoints[c] = raw >= 0 && raw < jointSlots.length ? jointSlots[raw] : -1;
                outWeights[c] = weights[vertex * 4 + c];
            }
        } else if (rigidSlot >= 0) {
            outJoints[0] = rigidSlot;
            outWeights[0] = 1f;
        } else {
            localPos = world.transformPosition(localPos);
            if (normals != null) {
                localNormal = world.transformDirection(localNormal);
            }
        }
        Vec3 normal = GltfMath.isFiniteNonZero(localNormal) ? localNormal.normalize() : new Vec3(0, 1, 0);
        corner[slot] = new SkinnedModel.Vertex(localPos, normal, u, flipV ? 1f - v : v, outJoints, outWeights);
        return true;
    }
}
