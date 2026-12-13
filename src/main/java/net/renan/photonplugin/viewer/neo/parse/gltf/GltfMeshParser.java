package net.renan.photonplugin.viewer.neo.parse.gltf;

import net.mcreator.ui.init.L10N;
import net.renan.photonplugin.viewer.common.json.MinimalJsonParser;
import net.renan.photonplugin.viewer.neo.model.mesh.ObjMesh;
import net.renan.photonplugin.viewer.neo.model.skin.SkinnedModel;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

public final class GltfMeshParser {
    private static final int GLB_MAGIC = 0x46546C67;
    private static final int CHUNK_JSON = 0x4E4F534A;
    private static final int CHUNK_BIN = 0x004E4942;

    private GltfMeshParser() {
    }

    public static ObjMesh parse(byte[] bytes, boolean flipV) {
        return new GltfStaticReader(load(bytes), flipV).read();
    }

    public static SkinnedModel parseAnimated(byte[] bytes, boolean flipV) {
        return new GltfAnimatedReader(load(bytes), flipV).read();
    }

    // A binary file (.glb, version 2) holds a JSON chunk and usually a BIN chunk; otherwise the bytes are the JSON of a
    // .gltf.
    private static GltfDocument load(byte[] bytes) {
        ByteBuffer buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        Map<String, Object> root;
        byte[] glbBin = null;
        if (bytes.length >= 12 && buffer.getInt(0) == GLB_MAGIC) {
            GlbChunks chunks = readGlbChunks(buffer, bytes.length);
            root = MinimalJsonParser.asMap(MinimalJsonParser.parse(new String(chunks.json, StandardCharsets.UTF_8)));
            glbBin = chunks.bin;
        } else {
            root = MinimalJsonParser.asMap(MinimalJsonParser.parse(new String(bytes, StandardCharsets.UTF_8)));
        }
        return new GltfDocument(root, glbBin);
    }

    private static GlbChunks readGlbChunks(ByteBuffer buffer, int length) {
        int version = buffer.getInt(4);
        if (version != 2) {
            throw new IllegalArgumentException(L10N.t("plugin.photon.resourcemenu.fx.viewer.error.glb_version", version));
        }
        byte[] json = null;
        byte[] bin = null;
        int offset = 12;
        while (offset + 8 <= length) {
            int chunkLength = buffer.getInt(offset);
            int chunkType = buffer.getInt(offset + 4);
            int dataStart = offset + 8;

            if (chunkLength < 0 || chunkLength > length - dataStart) {
                throw new IllegalArgumentException(L10N.t("plugin.photon.resourcemenu.fx.viewer.error.glb_truncated", offset));
            }
            if (chunkType == CHUNK_JSON && json == null) {
                json = new byte[chunkLength];
                buffer.get(dataStart, json);
            } else if (chunkType == CHUNK_BIN && bin == null) {
                bin = new byte[chunkLength];
                buffer.get(dataStart, bin);
            }
            offset = dataStart + chunkLength;
        }
        if (json == null) {
            throw new IllegalArgumentException(L10N.t("plugin.photon.resourcemenu.fx.viewer.error.glb_no_json"));
        }
        return new GlbChunks(json, bin);
    }

    private record GlbChunks(byte[] json, byte[] bin) {
    }
}
