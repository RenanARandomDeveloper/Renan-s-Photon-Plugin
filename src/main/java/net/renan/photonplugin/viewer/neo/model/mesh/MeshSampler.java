package net.renan.photonplugin.viewer.neo.model.mesh;

import net.renan.photonplugin.viewer.common.math.Vec3;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class MeshSampler {
    public static final MeshSampler EMPTY = new MeshSampler(List.of(), List.of(), List.of(), Map.of(), Map.of());
    private final Map<Long, Vec3> normals;
    private final Map<Long, float[]> uvs;
    private final List<Vec3> vertices;
    private final List<Edge> edges;
    private final List<Triangle> triangles;
    private final double edgeSumLength;
    private final double triangleSumArea;

    private MeshSampler(List<Vec3> vertices, List<Edge> edges, List<Triangle> triangles, Map<Long, Vec3> normals,
                        Map<Long, float[]> uvs) {
        this.normals = normals;
        this.uvs = uvs;
        this.vertices = vertices;
        this.edges = edges;
        this.triangles = triangles;
        double lengthSum = 0;
        for (Edge edge : edges) {
            lengthSum += edge.length();
        }
        this.edgeSumLength = lengthSum;
        double areaSum = 0;
        for (Triangle triangle : triangles) {
            areaSum += triangle.area();
        }
        this.triangleSumArea = areaSum;
    }

    public static MeshSampler of(ObjMesh mesh) {
        return of(mesh, -1);
    }

    // submesh >= 0: emit only from that submesh's vertices, edges and triangles. The smooth normal and the texture
    // coordinate of a point still come from every face of the model, as the welded vertex does in Photon.
    public static MeshSampler of(ObjMesh mesh, int submesh) {
        if (mesh.isEmpty()) {
            return EMPTY;
        }
        Map<Long, Vec3> vertexByKey = new LinkedHashMap<>();
        Map<Long, Edge> edgeByKey = new LinkedHashMap<>();
        List<Triangle> triangles = new ArrayList<>(mesh.triangles().size());
        Map<Long, Vec3> normalByKey = new LinkedHashMap<>();
        Map<Long, float[]> uvByKey = new LinkedHashMap<>();
        for (ObjMesh.Triangle tri : mesh.triangles()) {
            uvByKey.putIfAbsent(vertexKey(tri.a().position()), new float[]{tri.a().u(), tri.a().v()});
            uvByKey.putIfAbsent(vertexKey(tri.b().position()), new float[]{tri.b().u(), tri.b().v()});
            uvByKey.putIfAbsent(vertexKey(tri.c().position()), new float[]{tri.c().u(), tri.c().v()});
            Vec3 a = tri.a().position();
            Vec3 b = tri.b().position();
            Vec3 c = tri.c().position();
            boolean emits = submesh < 0 || tri.submesh() == submesh;
            if (emits) {
                addVertex(vertexByKey, a);
                addVertex(vertexByKey, b);
                addVertex(vertexByKey, c);
                addEdge(edgeByKey, a, b);
                addEdge(edgeByKey, b, c);
                addEdge(edgeByKey, c, a);
            }
            double area = triangleArea(a, b, c);
            // the model's own vertex normal when it has one, else the face's
            Vec3 face = Vec3.cross(new Vec3(b).sub(a), new Vec3(c).sub(a));
            face = face.lengthSquared() > 1e-18f ? face.normalize() : new Vec3(0, 1, 0);
            Vec3 na = vertexNormal(tri.a(), face), nb = vertexNormal(tri.b(), face), nc = vertexNormal(tri.c(), face);
            accumulate(normalByKey, a, na);
            accumulate(normalByKey, b, nb);
            accumulate(normalByKey, c, nc);
            if (emits && area > 0) {
                triangles.add(new Triangle(a, b, c, area, na, nb, nc, new float[]{
                        tri.a().u(), tri.a().v(), tri.b().u(), tri.b().v(), tri.c().u(), tri.c().v()}));
            }
        }
        for (Vec3 n : normalByKey.values()) {
            if (n.lengthSquared() > 1e-18f) {
                n.normalize();
            } else {
                n.set(0, 1, 0);
            }
        }
        return new MeshSampler(new ArrayList<>(vertexByKey.values()), new ArrayList<>(edgeByKey.values()), triangles,
                normalByKey, uvByKey);
    }

    private static Vec3 vertexNormal(ObjMesh.Vertex v, Vec3 face) {
        Vec3 n = v.normal();
        return n != null && n.lengthSquared() > 1e-12f ? new Vec3(n).normalize() : face;
    }

    private static void accumulate(Map<Long, Vec3> byKey, Vec3 position, Vec3 normal) {
        byKey.computeIfAbsent(vertexKey(position), k -> new Vec3()).add(normal);
    }

    private static void addVertex(Map<Long, Vec3> byKey, Vec3 v) {
        byKey.putIfAbsent(vertexKey(v), v);
    }

    private static void addEdge(Map<Long, Edge> byKey, Vec3 a, Vec3 b) {
        double length = new Vec3(a).sub(b).length();
        if (length <= 0) {
            return;
        }
        long ka = vertexKey(a);
        long kb = vertexKey(b);
        long key = ka < kb ? (ka * 1_000_003L) ^ kb : (kb * 1_000_003L) ^ ka;
        byKey.putIfAbsent(key, new Edge(a, b, length));
    }

    private static double triangleArea(Vec3 a, Vec3 b, Vec3 c) {
        Vec3 cross = Vec3.cross(new Vec3(b).sub(a), new Vec3(c).sub(a));
        return 0.5 * cross.length();
    }

    private static long vertexKey(Vec3 v) {
        int qx = Math.round(v.x * 4096f);
        int qy = Math.round(v.y * 4096f);
        int qz = Math.round(v.z * 4096f);
        return (((long) qx & 0x1FFFFF) << 42) | (((long) qy & 0x1FFFFF) << 21) | ((long) qz & 0x1FFFFF);
    }

    // The smooth normal at a mesh point (shared by every face meeting there): used by vertex and edge emission
    public Vec3 normalAt(Vec3 position) {
        Vec3 n = normals.get(vertexKey(position));
        return n == null ? new Vec3(0, 1, 0) : new Vec3(n);
    }

    // The texture coordinate of a mesh point (the first face corner there): used by vertex and edge emission
    public float[] uvAt(Vec3 position) {
        float[] uv = uvs.get(vertexKey(position));
        return uv == null ? new float[]{0f, 0f} : uv;
    }

    public boolean isEmpty() {
        return vertices.isEmpty();
    }

    public Vec3 randomVertex(float t) {
        if (vertices.isEmpty()) {
            return null;
        }
        int index = Math.min(vertices.size() - 1, (int) (vertices.size() * t));
        return vertices.get(index);
    }

    public Edge randomEdge(float t) {
        if (edges.isEmpty()) {
            return null;
        }
        double target = t * edgeSumLength;
        double cumulative = 0;
        for (Edge edge : edges) {
            if (target <= edge.length() + cumulative) {
                return edge;
            }
            cumulative += edge.length();
        }
        return edges.get(edges.size() - 1);
    }

    // Walks the edges in order by length (the ordered spawn modes): where `fraction` of the total length lands
    public EdgePoint edgeAt(double fraction) {
        if (edges.isEmpty() || edgeSumLength <= 0) {
            return null;
        }
        double target = fraction * edgeSumLength;
        double cumulative = 0;
        for (Edge edge : edges) {
            if (target <= cumulative + edge.length()) {
                return new EdgePoint(edge, edge.length() > 1e-12 ? (float) ((target - cumulative) / edge.length()) : 0f);
            }
            cumulative += edge.length();
        }
        return new EdgePoint(edges.get(edges.size() - 1), 1f);
    }

    public int vertexCount() {
        return vertices.size();
    }

    public Vec3 vertex(int index) {
        return vertices.get(index);
    }

    public Triangle randomTriangle(float t) {
        if (triangles.isEmpty()) {
            return null;
        }
        double target = t * triangleSumArea;
        double cumulative = 0;
        for (Triangle triangle : triangles) {
            if (target <= triangle.area() + cumulative) {
                return triangle;
            }
            cumulative += triangle.area();
        }
        return triangles.get(triangles.size() - 1);
    }

    public record Edge(Vec3 a, Vec3 b, double length) {
    }

    public record EdgePoint(Edge edge, float along) {
    }

    // uv: u,v of a, b, c in turn (null when unknown)
    public record Triangle(Vec3 a, Vec3 b, Vec3 c, double area, Vec3 na, Vec3 nb, Vec3 nc, float[] uv) {
        public Triangle(Vec3 a, Vec3 b, Vec3 c, double area, Vec3 na, Vec3 nb, Vec3 nc) {
            this(a, b, c, area, na, nb, nc, null);
        }

        public Triangle(Vec3 a, Vec3 b, Vec3 c, double area) {
            this(a, b, c, area, null, null, null, null);
        }
    }
}
