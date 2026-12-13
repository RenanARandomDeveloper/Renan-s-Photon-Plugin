package net.renan.photonplugin.viewer.neo.parse.object;

import net.renan.photonplugin.viewer.common.nbt.NbtTag;
import net.renan.photonplugin.viewer.neo.model.number.NumberFunction;
import net.renan.photonplugin.viewer.neo.model.number.NumberFunction3;
import net.renan.photonplugin.viewer.neo.model.shape.*;
import net.renan.photonplugin.viewer.neo.parse.FxNbtParser;
import net.renan.photonplugin.viewer.neo.parse.NumberFunctionParser;

public final class ShapeParser {
    private ShapeParser() {
    }

    public static ShapeSetting parseShapeSetting(NbtTag.CompoundTag shapeSettingTag) {
        EmitterShape shape = parseShape(shapeSettingTag.getCompound("shape"));
        NumberFunction3 rotation = NumberFunctionParser.parse3(shapeSettingTag.get("rotation"), 0, 0, 0);
        NumberFunction3 scale = NumberFunctionParser.parse3(shapeSettingTag.get("scale"), 1, 1, 1);
        NumberFunction3 position = NumberFunctionParser.parse3(shapeSettingTag.get("position"), 0, 0, 0);
        // files from before the module had a toggle stay enabled
        boolean enable = shapeSettingTag.getBoolean("_enable", true);
        return new ShapeSetting(shape, rotation, scale, position, enable,
                shapeSettingTag.getBoolean("alignToDirection", false),
                shapeSettingTag.getFloat("randomDirectionAmount", 0f),
                shapeSettingTag.getFloat("sphericalDirectionAmount", 0f),
                shapeSettingTag.getFloat("randomPositionAmount", 0f),
                parseTexture(shapeSettingTag.getCompound("texture")));
    }

    // Photon's shape texture mask. The clip channel is stored by name (Red, Green, Blue, Alpha).
    private static ShapeTexture parseTexture(NbtTag.CompoundTag tag) {
        String clip = tag.getString("clipChannel", "Alpha");
        ShapeTexture.ClipChannel channel = ShapeTexture.ClipChannel.ALPHA;
        for (ShapeTexture.ClipChannel candidate : ShapeTexture.ClipChannel.values()) {
            if (candidate.name().equalsIgnoreCase(clip)) {
                channel = candidate;
            }
        }
        return new ShapeTexture(tag.getBoolean("_enable", false), tag.getString("texture", ""), channel,
                tag.getFloat("clipThreshold", 0f), tag.getBoolean("colorAffectsParticles", true),
                tag.getBoolean("alphaAffectsParticles", true), tag.getBoolean("bilinear", true),
                tag.getInt("uvChannel", 0));
    }

    private static EmitterShape parseShape(NbtTag.CompoundTag wrapper) {
        String type = wrapper.getString("type", "cone");
        NbtTag.CompoundTag data = wrapper.getCompound("data");
        return switch (type) {
            case "circle" -> new CircleShape(
                    data.getFloat("radius", 0.5f),
                    data.getFloat("radiusThickness", 1),
                    data.getFloat("arc", 360),
                    parseShapeArc(data.getCompound("shapeArc")));
            case "sphere" -> new SphereShape(
                    data.getFloat("radius", 0.5f),
                    data.getFloat("radiusThickness", 1),
                    data.getFloat("arc", 360),
                    parseShapeArc(data.getCompound("shapeArc")));
            case "box" -> new BoxShape(parseBoxEmitFrom(data.getString("emitFrom", "Volume")));
            case "cylinder" -> new CylinderShape(
                    data.getFloat("radius", 0.5f),
                    data.getFloat("radiusThickness", 1),
                    data.getFloat("arc", 360),
                    parseShapeArc(data.getCompound("shapeArc")));
            case "dot" -> new DotShape();
            case "function" ->
                    new FunctionShape(data.getString("x", "0"), data.getString("y", "0"), data.getString("z", "0"),
                            data.getString("speedX", "0"), data.getString("speedY", "0"), data.getString("speedZ", "0"));
            case "cone" -> new ConeShape(
                    data.getFloat("angle", 25),
                    data.getFloat("radius", 0.5f),
                    data.getFloat("radiusThickness", 1),
                    data.getFloat("arc", 360),
                    parseShapeArc(data.getCompound("shapeArc")),
                    "Volume".equals(data.getString("emitFrom", "Base")),
                    data.getFloat("length", 5f));
            case "hemisphere" -> new HemisphereShape(
                    data.getFloat("radius", 0.5f),
                    data.getFloat("radiusThickness", 1),
                    data.getFloat("arc", 360),
                    parseShapeArc(data.getCompound("shapeArc")));
            case "edge" -> new EdgeShape(data.getFloat("radius", 1f), parseShapeArc(data.getCompound("shapeArc")));
            case "mesh" -> {
                // useNormals defaults to true in 2.2.12; the data fixer stamps false into older files
                yield new MeshShape(parseMeshShapeType(data.getString("type", "Triangle")),
                        FxNbtParser.parseModelSource(data.getCompound("meshData")),
                        parseShapeArc(data.getCompound("spawnMode")),
                        data.getBoolean("useNormals", true), data.getFloat("normalOffset", 0f),
                        data.getBoolean("singleMaterial", false), data.getInt("materialIndex", 0));
            }
            default -> new DotShape();
        };
    }

    private static MeshShape.Type parseMeshShapeType(String s) {
        return switch (s) {
            case "Vertex" -> MeshShape.Type.VERTEX;
            case "Edge" -> MeshShape.Type.EDGE;
            default -> MeshShape.Type.TRIANGLE;
        };
    }

    private static BoxShape.EmitFrom parseBoxEmitFrom(String s) {
        return switch (s) {
            case "Shell" -> BoxShape.EmitFrom.SHELL;
            case "Edge" -> BoxShape.EmitFrom.EDGE;
            default -> BoxShape.EmitFrom.VOLUME;
        };
    }

    private static ShapeArcSetting parseShapeArc(NbtTag.CompoundTag shapeArcTag) {
        String mode = shapeArcTag.getString("arcMode", "Random");
        float spread = shapeArcTag.getFloat("arcSpread", 0f);
        NumberFunction speed = NumberFunctionParser.parse(shapeArcTag.get("arcSpeed"), 1);
        return new ShapeArcSetting(mode, spread, speed);
    }
}
