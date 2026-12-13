package net.renan.photonplugin.viewer.neo.model.mesh;

import net.renan.photonplugin.viewer.common.math.Vec3;

import java.util.List;

// submeshCount: how many submeshes the model has (Photon makes one per glTF primitive, in file order, and none for
// an OBJ or a JSON model); every triangle says which one it belongs to. Only the mesh shape's single-material option
// reads this.
public record ObjMesh(List<Triangle> triangles, int submeshCount) {
    public static final ObjMesh EMPTY = new ObjMesh(List.of());

    public ObjMesh(List<Triangle> triangles) {
        this(triangles, countOf(triangles));
    }

    private static int countOf(List<Triangle> triangles) {
        int highest = 0;
        for (Triangle triangle : triangles) {
            highest = Math.max(highest, triangle.submesh());
        }
        return highest + 1;
    }

    public boolean isEmpty() {
        return triangles.isEmpty();
    }

    public record Vertex(Vec3 position, float u, float v, Vec3 normal) {
    }

    public record Triangle(Vertex a, Vertex b, Vertex c, String textureOverride, float shade, int submesh) {
        public Triangle(Vertex a, Vertex b, Vertex c) {
            this(a, b, c, null, 1f, 0);
        }

        public Triangle(Vertex a, Vertex b, Vertex c, String textureOverride, float shade) {
            this(a, b, c, textureOverride, shade, 0);
        }
    }
}
