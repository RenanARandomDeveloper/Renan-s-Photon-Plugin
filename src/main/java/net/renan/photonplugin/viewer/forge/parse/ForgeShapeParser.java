package net.renan.photonplugin.viewer.forge.parse;

import net.renan.photonplugin.viewer.common.nbt.NbtTag.CompoundTag;
import net.renan.photonplugin.viewer.forge.config.ForgeConfig.*;

import java.util.List;
import java.util.Locale;

final class ForgeShapeParser {
    private ForgeShapeParser() {
    }

    static void readShape(CompoundTag c, ShapeCfg out, ForgeScene scene) {
        out.position = ForgeFields.fn3(c, "position", out.position);
        out.rotation = ForgeFields.fn3(c, "rotation", out.rotation);
        out.scale = ForgeFields.fn3(c, "scale", out.scale);
        CompoundTag s = c.getCompound("shape");
        if (s.entries().isEmpty()) {
            return;
        }
        String type = ForgeNbt.string(s, "_type", "cone").toLowerCase(Locale.ROOT);
        ShapeDef def = out.shape;
        switch (type) {
            case "dot", "box", "circle", "cone", "cylinder", "sphere", "function", "mesh" -> def.type = type;
            default -> {
                scene.notes.add("unknown emitter shape '" + type + "'; cone used");
                def.type = "cone";
            }
        }
        def.radius = ForgeNbt.real(s, "radius", def.radius);
        def.radiusThickness = ForgeNbt.real(s, "radiusThickness", def.radiusThickness);
        def.arc = ForgeNbt.real(s, "arc", def.arc);
        def.angle = ForgeNbt.real(s, "angle", def.angle);
        def.boxType = ForgeNbt.enumValue(s, "emitFrom", BoxType.class, def.boxType);
        if (def.type.equals("mesh")) {
            def.meshType = ForgeNbt.enumValue(s, "type", MeshType.class, def.meshType);
            readMesh(s.getCompound("mesh"), def.mesh);
        }
        if (def.type.equals("function")) {
            def.x = ForgeNbt.string(s, "x", def.x);
            def.y = ForgeNbt.string(s, "y", def.y);
            def.z = ForgeNbt.string(s, "z", def.z);
            def.speedX = ForgeNbt.string(s, "speedX", def.speedX);
            def.speedY = ForgeNbt.string(s, "speedY", def.speedY);
            def.speedZ = ForgeNbt.string(s, "speedZ", def.speedZ);
        }
    }

    private static void readMesh(CompoundTag c, MeshData out) {
        List<Float> v = ForgeNbt.floats(c.get("vertices"));
        for (int i = 0; i + 2 < v.size(); i += 3) {
            out.vertices.add(new float[]{v.get(i), v.get(i + 1), v.get(i + 2)});
        }
        List<Float> e = ForgeNbt.floats(c.get("edges"));
        for (int i = 0; i + 5 < e.size(); i += 6) {
            float[] a = {e.get(i), e.get(i + 1), e.get(i + 2)};
            float[] b = {e.get(i + 3), e.get(i + 4), e.get(i + 5)};
            out.edges.add(new float[][]{a, b});
            out.edgeLengths.add(Math.sqrt(sq(a[0] - b[0]) + sq(a[1] - b[1]) + sq(a[2] - b[2])));
        }
        List<Float> t = ForgeNbt.floats(c.get("triangles"));
        for (int i = 0; i + 8 < t.size(); i += 9) {
            float[] a = {t.get(i), t.get(i + 1), t.get(i + 2)};
            float[] b = {t.get(i + 3), t.get(i + 4), t.get(i + 5)};
            float[] d = {t.get(i + 6), t.get(i + 7), t.get(i + 8)};
            out.triangles.add(new float[][]{a, b, d});
            float nx = (b[1] - a[1]) * (d[2] - a[2]) - (b[2] - a[2]) * (d[1] - a[1]);
            float ny = (b[2] - a[2]) * (d[0] - a[0]) - (b[0] - a[0]) * (d[2] - a[2]);
            float nz = (b[0] - a[0]) * (d[1] - a[1]) - (b[1] - a[1]) * (d[0] - a[0]);
            out.triangleAreas.add(0.5 * Math.sqrt(nx * nx + ny * ny + nz * nz));
        }
        out.edgeSumLength = ForgeNbt.real(c, "sl", 0);
        out.triangleSumArea = ForgeNbt.real(c, "sa", 0);
    }

    private static float sq(float v) {
        return v * v;
    }
}
