package net.renan.photonplugin.viewer.neo.model.mesh;

import net.renan.photonplugin.viewer.common.math.Vec3;

import java.util.List;

public record ObjMesh(List<Triangle> triangles) {
    public static final ObjMesh EMPTY = new ObjMesh(List.of());

    public boolean isEmpty() {
        return triangles.isEmpty();
    }

    public record Vertex(Vec3 position, float u, float v, Vec3 normal) {
    }

    public record Triangle(Vertex a, Vertex b, Vertex c, String textureOverride, float shade) {
        public Triangle(Vertex a, Vertex b, Vertex c) {
            this(a, b, c, null, 1f);
        }
    }
}
