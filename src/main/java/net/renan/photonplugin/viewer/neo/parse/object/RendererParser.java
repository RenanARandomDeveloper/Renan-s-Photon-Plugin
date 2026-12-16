package net.renan.photonplugin.viewer.neo.parse.object;

import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.common.model.RenderSettings;
import net.renan.photonplugin.viewer.common.model.UvRect;
import net.renan.photonplugin.viewer.common.nbt.NbtTag;
import net.renan.photonplugin.viewer.neo.model.number.NumberFunction;
import net.renan.photonplugin.viewer.neo.model.number.Range;
import net.renan.photonplugin.viewer.neo.model.scene.MaterialLayer;
import net.renan.photonplugin.viewer.neo.model.scene.ModelSource;
import net.renan.photonplugin.viewer.neo.model.setting.ParticleRendererSetting;
import net.renan.photonplugin.viewer.neo.model.setting.ParticleRendererSetting.FacingDirection;
import net.renan.photonplugin.viewer.neo.model.setting.ParticleRendererSetting.FacingMode;
import net.renan.photonplugin.viewer.neo.model.setting.ParticleRendererSetting.RenderMode;
import net.renan.photonplugin.viewer.neo.model.setting.UvAnimation;
import net.renan.photonplugin.viewer.neo.parse.MaterialParser;
import net.renan.photonplugin.viewer.neo.parse.NbtValues;
import net.renan.photonplugin.viewer.neo.parse.NumberFunctionParser;
import net.renan.photonplugin.viewer.neo.parse.mesh.ModelSourceParser;

import java.util.ArrayList;
import java.util.List;

final class RendererParser {
    private RendererParser() {
    }

    static ParticleRendererSetting parseParticleRenderer(NbtTag.CompoundTag r) {
        RenderMode renderMode = switch (r.getString("renderMode", "Billboard")) {
            case "Horizontal" -> RenderMode.HORIZONTAL;
            case "Vertical" -> RenderMode.VERTICAL;
            case "VerticalBillboard" -> RenderMode.VERTICAL_BILLBOARD;
            case "StretchedBillboard" -> RenderMode.STRETCHED_BILLBOARD;
            case "Model" -> RenderMode.MODEL;
            case "None" -> RenderMode.NONE;
            default -> RenderMode.BILLBOARD;
        };
        FacingMode facingMode = switch (r.getString("facingMode", "DEFAULT")) {
            case "FACING_CAMERA" -> FacingMode.FACING_CAMERA;
            case "WORLD" -> FacingMode.WORLD;
            case "LOCAL" -> FacingMode.LOCAL;
            case "VELOCITY" -> FacingMode.VELOCITY;
            case "ROTATE_Y" -> FacingMode.ROTATE_Y;
            case "LOOKAT_Y" -> FacingMode.LOOKAT_Y;
            case "LOOKAT_XYZ" -> FacingMode.LOOKAT_XYZ;
            case "LOOKAT_DIRECTION" -> FacingMode.LOOKAT_DIRECTION;
            case "EMITTER_TRANSFORM_XY" -> FacingMode.EMITTER_TRANSFORM_XY;
            case "EMITTER_TRANSFORM_XZ" -> FacingMode.EMITTER_TRANSFORM_XZ;
            case "EMITTER_TRANSFORM_YZ" -> FacingMode.EMITTER_TRANSFORM_YZ;
            case "DIRECTION_X" -> FacingMode.DIRECTION_X;
            case "DIRECTION_Y" -> FacingMode.DIRECTION_Y;
            case "DIRECTION_Z" -> FacingMode.DIRECTION_Z;
            default -> FacingMode.DEFAULT;
        };
        NbtTag.CompoundTag fd = r.getCompound("facingDirection");
        FacingDirection facingDirection = new FacingDirection(
                !"CUSTOM_DIRECTION".equals(fd.getString("mode", "DERIVE_FROM_VELOCITY"))
                        ? FacingDirection.Mode.DERIVE_FROM_VELOCITY
                        : FacingDirection.Mode.CUSTOM,
                fd.getFloat("minSpeedThreshold", 0.01f), NbtValues.parseVec3(fd.getList("customDirection"), 0, 1, 0));
        Vec3 pivot = NbtValues.parseVec3(r.getList("modelPivot"), 0, 0, 0);
        ModelSource modelSource = ModelSourceParser.parse(r.getCompound("model"));
        List<MaterialLayer> materials = MaterialParser.parseMaterials(r);
        return new ParticleRendererSetting(renderMode, facingMode, facingDirection, parseRenderSettings(r),
                r.getFloat("velocityScale", 0), r.getFloat("lengthScale", 2), pivot, modelSource, materials,
                r.getBoolean("shade", true), NbtValues.parseVec3(r.getList("pivot"), 0, 0, 0),
                r.getFloat("cameraVelocityScale", 0), r.getFloat("maxParticleSize", 0.5f),
                r.getBoolean("freeformStretching", false), r.getBoolean("rotateWithStretchDirection", true),
                r.getBoolean("legacyStretch", false));
    }

    static RenderSettings parseRenderSettings(NbtTag.CompoundTag r) {
        RenderSettings.Layer layer = "Opaque".equals(r.getString("layer", "Translucent"))
                ? RenderSettings.Layer.OPAQUE : RenderSettings.Layer.TRANSLUCENT;
        RenderSettings.VertexSorting sorting = RenderSettings.VertexSorting.parse(r.getString("vertexSortingMode", "NONE"));
        // adds the sorting layer, sort-by-distance and the fudge; files without them use the defaults
        NbtTag.CompoundTag portalTag = r.getCompound("portal");
        RenderSettings.Portal portal = portalTag.getBoolean("_enable", false)
                ? new RenderSettings.Portal(RenderSettings.Portal.Role.parse(portalTag.getString("role", "MASK")),
                portalTag.getString("group", "default"), portalTag.getFloat("cutoff", 0.5f))
                : null;
        return new RenderSettings(layer, r.getInt("orderInLayer", 0), sorting, r.getInt("sortingLayer", 0),
                r.getBoolean("sortByDistance", false), r.getFloat("sortingFudge", 0f), List.of(), null, null,
                portal);
    }

    static UvAnimation parseUvAnimation(NbtTag.CompoundTag uv) {
        boolean enable = uv.getBoolean("_enable", false);
        int[] tiles = parseTiles(uv.get("tiles"));
        UvAnimation.Animation animation =
                "SingleRow".equals(uv.getString("animation", "WholeSheet"))
                        ? UvAnimation.Animation.SINGLE_ROW
                        : UvAnimation.Animation.WHOLE_SHEET;
        NumberFunction frameOverTime = NumberFunctionParser.parse(uv.get("frameOverTime"), 0);
        NumberFunction startFrame = NumberFunctionParser.parse(uv.get("startFrame"), 0);
        float cycle = uv.getFloat("cycle", 1);
        UvAnimation.Mode mode = "Sprites".equals(uv.getString("mode", "Grid"))
                ? UvAnimation.Mode.SPRITES : UvAnimation.Mode.GRID;
        UvAnimation.RowMode rowMode = switch (uv.getString("rowMode", "Random")) {
            case "Custom" -> UvAnimation.RowMode.CUSTOM;
            case "MeshIndex" -> UvAnimation.RowMode.MESH_INDEX;
            default -> UvAnimation.RowMode.RANDOM;
        };
        UvAnimation.TimeMode timeMode = switch (uv.getString("timeMode", "Lifetime")) {
            case "Speed" -> UvAnimation.TimeMode.SPEED;
            case "FPS" -> UvAnimation.TimeMode.FPS;
            default -> UvAnimation.TimeMode.LIFETIME;
        };
        NbtTag.CompoundTag range = uv.getCompound("speedRange");
        Range speedRange = range.has("a") || range.has("b")
                ? new Range(range.getFloat("a", 0), range.getFloat("b", 1)) : UvAnimation.DEFAULT_SPEED_RANGE;
        List<UvRect> sprites = new ArrayList<>();
        NbtTag.ListTag spriteList = uv.getCompound("_additional").getList("sprites");
        if (spriteList != null) {
            for (int i = 0; i < spriteList.size(); i++) {
                if (spriteList.get(i) instanceof NbtTag.CompoundTag s) {
                    sprites.add(new UvRect(s.getFloat("u0", 0), s.getFloat("v0", 0), s.getFloat("u1", 1),
                            s.getFloat("v1", 1)));
                }
            }
        }
        return new UvAnimation(enable, tiles[0], tiles[1], animation, frameOverTime, startFrame, cycle, mode, rowMode,
                uv.getInt("rowIndex", 0), timeMode, uv.getFloat("fps", 20f), speedRange,
                uv.getBoolean("legacyChannels", false), uv.getBoolean("applyToUV0", true), sprites);
    }

    private static int[] parseTiles(NbtTag tag) {
        if (tag instanceof NbtTag.ListTag list && list.size() >= 2) {
            int x = intAt(list, 0);
            int y = intAt(list, 1);
            return new int[]{Math.max(1, x), Math.max(1, y)};
        }
        if (tag instanceof NbtTag.IntArrayTag(int[] value) && value.length >= 2) {
            return new int[]{Math.max(1, value[0]), Math.max(1, value[1])};
        }
        return new int[]{1, 1};
    }

    private static int intAt(NbtTag.ListTag list, int index) {
        return switch (list.get(index)) {
            case NbtTag.IntTag i -> i.value();
            case NbtTag.ShortTag s -> s.value();
            case NbtTag.ByteTag b -> b.value();
            case NbtTag.FloatTag f -> (int) f.value();
            case NbtTag.DoubleTag d -> (int) d.value();
            default -> 1;
        };
    }
}
