package net.renan.photonplugin.viewer.neo.parse.gltf;

import net.renan.photonplugin.viewer.common.json.MinimalJsonParser;
import net.renan.photonplugin.viewer.common.math.Mat4;
import net.renan.photonplugin.viewer.common.math.Quat;
import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.neo.model.skin.Skeleton;

import java.util.List;
import java.util.Map;

// Math helpers for reading glTF nodes. As in the glTF format, a node's transform is either a "matrix" (16 numbers,
// column major) or a translation, a rotation and a scale.
final class GltfMath {
    private GltfMath() {
    }

    // A matrix with 16 or more numbers takes precedence over the TRS properties. A shorter, non-empty matrix is invalid,
    // so the node uses the identity transform.
    static Mat4 localTransform(Map<String, Object> node) {
        List<Object> m = MinimalJsonParser.asList(node.get("matrix"));
        if (m.size() >= 16) {
            float[] values = new float[16];
            for (int i = 0; i < 16; i++) {
                values[i] = (float) MinimalJsonParser.asDouble(m.get(i), 0);
            }
            return Mat4.fromColumnMajor(values);
        }
        if (!m.isEmpty()) {
            return Mat4.identity();
        }
        Vec3 t = vec3(node.get("translation"), 0, 0, 0);
        Quat r = quat(node.get("rotation"));
        Vec3 s = vec3(node.get("scale"), 1, 1, 1);
        return Mat4.fromTRS(t, r, s);
    }

    // A missing or short array gives the defaults
    private static Vec3 vec3(Object arr, float dx, float dy, float dz) {
        List<Object> list = MinimalJsonParser.asList(arr);
        if (list.size() < 3) {
            return new Vec3(dx, dy, dz);
        }
        return new Vec3(
                (float) MinimalJsonParser.asDouble(list.get(0), dx),
                (float) MinimalJsonParser.asDouble(list.get(1), dy),
                (float) MinimalJsonParser.asDouble(list.get(2), dz));
    }

    private static Quat quat(Object arr) {
        List<Object> list = MinimalJsonParser.asList(arr);
        if (list.size() < 4) {
            return Quat.identity();
        }
        return new Quat(
                (float) MinimalJsonParser.asDouble(list.get(0), 0),
                (float) MinimalJsonParser.asDouble(list.get(1), 0),
                (float) MinimalJsonParser.asDouble(list.get(2), 0),
                (float) MinimalJsonParser.asDouble(list.get(3), 1));
    }

    // The node's transform as translation (3), rotation quaternion (4) and scale (3) floats, laid out like Skeleton
    // expects. A matrix is decomposed: translation from its last column, scale from the lengths of its axes and rotation
    // from the normalized axes (an axis without length keeps the identity one). Skew and mirroring aren't kept
    static float[] nodeTrs(Map<String, Object> node) {
        float[] trs = new float[Skeleton.FLOATS_PER_TRS];
        List<Object> m = MinimalJsonParser.asList(node.get("matrix"));
        Vec3 t;
        Quat r;
        Vec3 s;
        if (m.size() >= 16) {
            float[] values = new float[16];
            for (int i = 0; i < 16; i++) {
                values[i] = (float) MinimalJsonParser.asDouble(m.get(i), 0);
            }
            Mat4 mat = Mat4.fromColumnMajor(values);
            t = new Vec3(mat.m[12], mat.m[13], mat.m[14]);
            Vec3 c0 = new Vec3(mat.m[0], mat.m[1], mat.m[2]);
            Vec3 c1 = new Vec3(mat.m[4], mat.m[5], mat.m[6]);
            Vec3 c2 = new Vec3(mat.m[8], mat.m[9], mat.m[10]);
            s = new Vec3(c0.length(), c1.length(), c2.length());
            r = quatFromAxes(s.x > 1e-8f ? c0.mul(1f / s.x) : new Vec3(1, 0, 0),
                    s.y > 1e-8f ? c1.mul(1f / s.y) : new Vec3(0, 1, 0),
                    s.z > 1e-8f ? c2.mul(1f / s.z) : new Vec3(0, 0, 1));
        } else {
            t = vec3(node.get("translation"), 0, 0, 0);
            r = quat(node.get("rotation"));
            s = vec3(node.get("scale"), 1, 1, 1);
        }
        trs[0] = t.x;
        trs[1] = t.y;
        trs[2] = t.z;
        trs[3] = r.x;
        trs[4] = r.y;
        trs[5] = r.z;
        trs[6] = r.w;
        trs[7] = s.x;
        trs[8] = s.y;
        trs[9] = s.z;
        return trs;
    }

    // Rotation matrix (given by its columns) to quaternion. The branch with the largest of the trace, x, y or z is used
    // so the division stays stable
    private static Quat quatFromAxes(Vec3 x, Vec3 y, Vec3 z) {
        float trace = x.x + y.y + z.z;
        if (trace > 0) {
            float s = (float) Math.sqrt(trace + 1f) * 2f;
            return new Quat((y.z - z.y) / s, (z.x - x.z) / s, (x.y - y.x) / s, s / 4f);
        } else if (x.x > y.y && x.x > z.z) {
            float s = (float) Math.sqrt(1f + x.x - y.y - z.z) * 2f;
            return new Quat(s / 4f, (y.x + x.y) / s, (z.x + x.z) / s, (y.z - z.y) / s);
        } else if (y.y > z.z) {
            float s = (float) Math.sqrt(1f + y.y - x.x - z.z) * 2f;
            return new Quat((y.x + x.y) / s, s / 4f, (z.y + y.z) / s, (z.x - x.z) / s);
        } else {
            float s = (float) Math.sqrt(1f + z.z - x.x - y.y) * 2f;
            return new Quat((z.x + x.z) / s, (z.y + y.z) / s, s / 4f, (x.y - y.x) / s);
        }
    }

    // False for NaN, infinity and vectors too short to be normalized
    static boolean isFiniteNonZero(Vec3 v) {
        float len2 = v.lengthSquared();
        return Float.isFinite(len2) && len2 > 1.0e-20f;
    }

    // Unit normal of the triangle (counter-clockwise a, b, c). A degenerate triangle gets (0, 0, 1)
    static Vec3 faceNormal(Vec3 a, Vec3 b, Vec3 c) {
        Vec3 normal = Vec3.cross(new Vec3(b).sub(a), new Vec3(c).sub(a));
        float len = normal.length();
        return len < 1.0e-6f ? new Vec3(0, 0, 1) : normal.mul(1f / len);
    }
}
