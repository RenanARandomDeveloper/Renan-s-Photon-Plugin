package net.renan.photonplugin.viewer.neo.parse.gltf;

import net.renan.photonplugin.viewer.common.json.MinimalJsonParser;
import net.renan.photonplugin.viewer.common.math.Mat4;
import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.neo.model.mesh.ObjMesh;

import java.util.*;

final class GltfStaticReader {
    private final GltfDocument doc;
    private final boolean flipV;
    private final List<ObjMesh.Triangle> triangles = new ArrayList<>();
    // Photon gives every primitive a submesh index in the order the nodes are walked, even one that adds nothing
    private int submesh;

    GltfStaticReader(GltfDocument doc, boolean flipV) {
        this.doc = doc;
        this.flipV = flipV;
    }

    private static ObjMesh.Vertex withNormal(ObjMesh.Vertex v, Vec3 normal) {
        return new ObjMesh.Vertex(v.position(), v.u(), v.v(), normal);
    }

    private static float[] normalMatrix(float determinant, Mat4 world) {
        return Float.isFinite(determinant) && Math.abs(determinant) > 1.0e-12f ? world.normalMatrix3x3() : null;
    }

    ObjMesh read() {
        List<Object> nodes = doc.list("nodes");
        List<Integer> roots = doc.sceneRoots();
        // A file with no scene takes as roots the nodes that are nobody's child.
        if (roots.isEmpty()) {
            Set<Integer> children = new HashSet<>();
            for (Object nodeObj : nodes) {
                Map<String, Object> node = MinimalJsonParser.asMap(nodeObj);
                for (Object k : MinimalJsonParser.asList(node.get("children"))) {
                    children.add((int) MinimalJsonParser.asDouble(k, -1));
                }
            }
            for (int i = 0; i < nodes.size(); i++) {
                if (!children.contains(i)) {
                    roots.add(i);
                }
            }
        }
        for (int nodeIndex : roots) {
            visitNode(nodes, nodeIndex, Mat4.identity(), 0);
        }
        return new ObjMesh(triangles, submesh);
    }

    // Walks the node tree from the roots, multiplying the transforms down to each mesh; the depth is limited so a
    // looping tree cannot hang the viewer.
    private void visitNode(List<Object> nodes, int index, Mat4 parent, int depth) {
        if (depth > GltfDocument.MAX_NODE_DEPTH || index < 0 || index >= nodes.size()) {
            return;
        }
        Map<String, Object> node = MinimalJsonParser.asMap(nodes.get(index));
        Mat4 world = parent.multiply(GltfMath.localTransform(node));
        if (node.containsKey("mesh")) {
            readMesh((int) MinimalJsonParser.asDouble(node.get("mesh"), -1), world);
        }
        for (Object child : MinimalJsonParser.asList(node.get("children"))) {
            visitNode(nodes, (int) MinimalJsonParser.asDouble(child, -1), world, depth + 1);
        }
    }

    private void readMesh(int meshIndex, Mat4 world) {
        List<Object> meshes = doc.list("meshes");
        if (meshIndex < 0 || meshIndex >= meshes.size()) {
            return;
        }
        float determinant = world.determinant3x3();

        float[] normalMatrix = normalMatrix(determinant, world);

        boolean mirrored = determinant < 0f;
        Map<String, Object> mesh = MinimalJsonParser.asMap(meshes.get(meshIndex));
        for (Object primitiveObj : MinimalJsonParser.asList(mesh.get("primitives"))) {
            try {
                readPrimitive(MinimalJsonParser.asMap(primitiveObj), world, normalMatrix, mirrored);
            } finally {
                submesh++;
            }
        }
    }

    private void readPrimitive(Map<String, Object> primitive, Mat4 world, float[] normalMatrix, boolean mirrored) {
        GltfDocument.Primitive data = doc.primitive(primitive, false);
        if (data == null) {
            return;
        }
        int vertexCount = data.vertexCount();
        float[] positions = data.positions();
        float[] normals = data.normals();
        float[] uvs = data.uvs();
        int[] indices = data.indices();

        for (int i = 0; i + 2 < indices.length; i += 3) {
            ObjMesh.Vertex[] corner = new ObjMesh.Vertex[3];
            boolean ok = true;
            for (int k = 0; k < 3 && ok; k++) {
                int src = (mirrored && k > 0) ? 3 - k : k;
                ok = fillCorner(corner, k, indices[i + src], vertexCount, positions, normals, uvs, world, normalMatrix);
            }
            if (!ok) {
                continue;
            }
            if (normals == null) {
                Vec3 faceNormal = GltfMath.faceNormal(corner[0].position(), corner[1].position(), corner[2].position());
                corner[0] = withNormal(corner[0], faceNormal);
                corner[1] = withNormal(corner[1], faceNormal);
                corner[2] = withNormal(corner[2], faceNormal);
            }
            triangles.add(new ObjMesh.Triangle(corner[0], corner[1], corner[2], null, 1f, submesh));
        }
    }

    private boolean fillCorner(ObjMesh.Vertex[] corner, int slot, int vertex, int vertexCount, float[] positions,
                               float[] normals, float[] uvs, Mat4 world, float[] normalMatrix) {
        if (vertex < 0 || vertex >= vertexCount) {
            return false;
        }
        Vec3 worldPos = world.transformPosition(new Vec3(positions[vertex * 3], positions[vertex * 3 + 1],
                positions[vertex * 3 + 2]));
        float u = uvs == null ? 0f : uvs[vertex * 2];
        float v = uvs == null ? 0f : uvs[vertex * 2 + 1];
        Vec3 normal = Vec3.zero();
        if (normals != null) {
            Vec3 localNormal = new Vec3(normals[vertex * 3], normals[vertex * 3 + 1], normals[vertex * 3 + 2]);
            normal = normalMatrix != null ? Mat4.transformDirection3x3(normalMatrix, localNormal) : localNormal;
            normal = GltfMath.isFiniteNonZero(normal) ? normal.normalize() : new Vec3(0, 1, 0);
        }
        corner[slot] = new ObjMesh.Vertex(worldPos, u, flipV ? 1f - v : v, normal);
        return true;
    }
}
