package net.renan.photonplugin.viewer.neo.parse.gltf;

import net.mcreator.ui.init.L10N;
import net.renan.photonplugin.viewer.common.json.MinimalJsonParser;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;

// Reads a glTF or GLB document: the buffers (the GLB's own binary chunk, or base64 data: URIs, since external files are
// not supported) and the accessors, as float arrays. An accessor that is sparse, too big or does not fit its buffer
// gives null, so the caller skips it; a buffer that cannot be read throws.
final class GltfDocument {
    static final int MAX_NODE_DEPTH = 64;
    // Largest number of elements an accessor may declare, so a broken file cannot ask for huge arrays.
    private static final int MAX_ACCESSOR_COUNT = 4_000_000;

    private final Map<String, Object> root;
    private final byte[] glbBin;
    private final List<byte[]> buffers = new ArrayList<>();

    // Decodes the declared buffers all at once, so a broken buffer fails before any other read.
    GltfDocument(Map<String, Object> root, byte[] glbBin) {
        this.root = root;
        this.glbBin = glbBin;
        decodeBuffers();
    }

    private static int[] sequence(int count) {
        int[] out = new int[count];
        for (int i = 0; i < count; i++) {
            out[i] = i;
        }
        return out;
    }

    // The last element has to end inside the buffer. It is worked out in long, so a large stride cannot overflow.
    private static boolean fitsInBuffer(int base, int count, int stride, int elementSize, int bufferLimit) {
        if (base < 0 || count <= 0 || count > MAX_ACCESSOR_COUNT || stride < elementSize || elementSize < 0) {
            return false;
        }
        long lastElementEnd = (long) base + (long) (count - 1) * stride + elementSize;
        return lastElementEnd <= bufferLimit;
    }

    // componentType is the glTF code: 5120 byte, 5121 unsigned byte, 5122 short, 5123 unsigned short, 5125 unsigned
    // int, 5126 float. Normalized integers become 0..1 (unsigned) or -1..1 (signed).
    private static float readComponent(ByteBuffer data, int at, int componentType, boolean normalized) {
        return switch (componentType) {
            case 5120 -> normalized ? Math.max(data.get(at) / 127f, -1f) : data.get(at);
            case 5121 -> normalized ? (data.get(at) & 0xFF) / 255f : (data.get(at) & 0xFF);
            case 5122 -> normalized ? Math.max(data.getShort(at) / 32767f, -1f) : data.getShort(at);
            case 5123 -> normalized ? (data.getShort(at) & 0xFFFF) / 65535f : (data.getShort(at) & 0xFFFF);
            case 5125 -> data.getInt(at);
            case 5126 -> data.getFloat(at);
            default -> 0f;
        };
    }

    private static int componentSize(int componentType) {
        return switch (componentType) {
            case 5120, 5121 -> 1;
            case 5122, 5123 -> 2;
            case 5125, 5126 -> 4;
            default -> 0;
        };
    }

    private static int componentsOf(String type) {
        return switch (type) {
            case "SCALAR" -> 1;
            case "VEC2" -> 2;
            case "VEC3" -> 3;
            case "VEC4" -> 4;
            default -> -1;
        };
    }

    List<Object> list(String name) {
        return MinimalJsonParser.asList(root.get(name));
    }

    // The root nodes of the scene the file selects (the first one by default).
    List<Integer> sceneRoots() {
        List<Object> scenes = list("scenes");
        List<Integer> roots = new ArrayList<>();
        int sceneIndex = (int) MinimalJsonParser.asDouble(root.get("scene"), 0);
        if (sceneIndex >= 0 && sceneIndex < scenes.size()) {
            Map<String, Object> scene = MinimalJsonParser.asMap(scenes.get(sceneIndex));
            for (Object n : MinimalJsonParser.asList(scene.get("nodes"))) {
                roots.add((int) MinimalJsonParser.asDouble(n, -1));
            }
        }
        return roots;
    }

    // A triangle-list primitive; null if it is not drawable. withJoints: also reads JOINTS_0 and WEIGHTS_0.
    Primitive primitive(Map<String, Object> primitive, boolean withJoints) {
        // Only triangle lists (mode 4) are drawn.
        int mode = (int) MinimalJsonParser.asDouble(primitive.get("mode"), 4);
        if (mode != 4) {
            return null;
        }
        Map<String, Object> attributes = MinimalJsonParser.asMap(primitive.get("attributes"));
        if (!attributes.containsKey("POSITION")) {
            return null;
        }
        float[] positions = readAccessor((int) MinimalJsonParser.asDouble(attributes.get("POSITION"), -1), 3);
        if (positions == null) {
            return null;
        }
        int vertexCount = positions.length / 3;
        float[] normals = attributeOf(attributes, "NORMAL", 3, vertexCount);
        float[] uvs = attributeOf(attributes, "TEXCOORD_0", 2, vertexCount);
        float[] joints = withJoints ? attributeOf(attributes, "JOINTS_0", 4, vertexCount) : null;
        float[] weights = withJoints ? attributeOf(attributes, "WEIGHTS_0", 4, vertexCount) : null;

        int[] indices = primitive.containsKey("indices")
                ? readIndices((int) MinimalJsonParser.asDouble(primitive.get("indices"), -1))
                : sequence(vertexCount);
        if (indices == null) {
            return null;
        }
        return new Primitive(positions, vertexCount, normals, uvs, joints, weights, indices);
    }

    private float[] attributeOf(Map<String, Object> attributes, String name, int components, int vertexCount) {
        if (!attributes.containsKey(name)) {
            return null;
        }
        float[] values = readAccessor((int) MinimalJsonParser.asDouble(attributes.get(name), -1), components);

        return values != null && values.length >= vertexCount * components ? values : null;
    }

    private void decodeBuffers() {
        List<Object> declared = list("buffers");
        for (int i = 0; i < declared.size(); i++) {
            Map<String, Object> buffer = MinimalJsonParser.asMap(declared.get(i));
            if (!buffer.containsKey("uri")) {
                if (i == 0 && glbBin != null) {
                    buffers.add(glbBin);
                    continue;
                }
                throw new IllegalArgumentException(
                        L10N.t("plugin.photon.resourcemenu.fx.viewer.error.buffer_no_uri", i));
            }
            String uri = MinimalJsonParser.asString(buffer.get("uri"), "");
            if (!uri.startsWith("data:")) {
                throw new IllegalArgumentException(L10N.t("plugin.photon.resourcemenu.fx.viewer.error.buffer_external", i, uri));
            }
            int comma = uri.indexOf(',');
            if (comma < 0 || uri.lastIndexOf("base64", comma) < 0) {
                throw new IllegalArgumentException(L10N.t("plugin.photon.resourcemenu.fx.viewer.error.buffer_not_base64", i));
            }
            buffers.add(Base64.getDecoder().decode(uri.substring(comma + 1)));
        }
    }

    // An accessor with no bufferView reads as zeros, as the glTF format says. A byteStride of 0 means the elements are
    // tightly packed.
    float[] readAccessor(int index, int components) {
        List<Object> accessors = list("accessors");
        if (index < 0 || index >= accessors.size()) {
            return null;
        }
        Map<String, Object> accessor = MinimalJsonParser.asMap(accessors.get(index));
        if (accessor.containsKey("sparse")) {
            return null;
        }
        int count = (int) MinimalJsonParser.asDouble(accessor.get("count"), 0);
        int componentType = (int) MinimalJsonParser.asDouble(accessor.get("componentType"), 0);
        int declared = componentsOf(MinimalJsonParser.asString(accessor.get("type"), ""));
        if (declared != components || count <= 0 || count > MAX_ACCESSOR_COUNT) {
            return null;
        }
        boolean normalized = MinimalJsonParser.asBoolean(accessor.get("normalized"), false);
        int componentSize = componentSize(componentType);
        if (componentSize == 0) {
            return null;
        }

        View view = bufferView(accessor);
        if (view == null) {
            return new float[count * components];
        }
        int stride = view.stride > 0 ? view.stride : components * componentSize;
        int base = view.offset + (int) MinimalJsonParser.asDouble(accessor.get("byteOffset"), 0);
        ByteBuffer data = view.data;
        if (!fitsInBuffer(base, count, stride, components * componentSize, data.limit())) {
            return null;
        }
        float[] out = new float[count * components];
        for (int i = 0; i < count; i++) {
            int element = base + i * stride;
            for (int c = 0; c < components; c++) {
                int at = element + c * componentSize;
                out[i * components + c] = readComponent(data, at, componentType, normalized);
            }
        }
        return out;
    }

    // Indices can only be unsigned byte, short or int.
    private int[] readIndices(int index) {
        List<Object> accessors = list("accessors");
        if (index < 0 || index >= accessors.size()) {
            return null;
        }
        Map<String, Object> accessor = MinimalJsonParser.asMap(accessors.get(index));
        if (accessor.containsKey("sparse")) {
            return null;
        }
        int count = (int) MinimalJsonParser.asDouble(accessor.get("count"), 0);
        int componentType = (int) MinimalJsonParser.asDouble(accessor.get("componentType"), 0);
        int componentSize = componentSize(componentType);
        if (componentSize == 0 || count <= 0 || count > MAX_ACCESSOR_COUNT) {
            return null;
        }
        View view = bufferView(accessor);
        if (view == null) {
            return null;
        }
        int stride = view.stride > 0 ? view.stride : componentSize;
        int base = view.offset + (int) MinimalJsonParser.asDouble(accessor.get("byteOffset"), 0);
        ByteBuffer data = view.data;
        if (!fitsInBuffer(base, count, stride, componentSize, data.limit())) {
            return null;
        }
        int[] out = new int[count];
        for (int i = 0; i < count; i++) {
            int at = base + i * stride;
            out[i] = switch (componentType) {
                case 5121 -> data.get(at) & 0xFF;
                case 5123 -> data.getShort(at) & 0xFFFF;
                case 5125 -> data.getInt(at);
                default -> -1;
            };
        }
        return out;
    }

    float[] readAccessorMat4(int index, int expectedCount) {
        List<Object> accessors = list("accessors");
        if (index < 0 || index >= accessors.size()) {
            return null;
        }
        Map<String, Object> accessor = MinimalJsonParser.asMap(accessors.get(index));
        int count = (int) MinimalJsonParser.asDouble(accessor.get("count"), 0);
        if (count < expectedCount || count > MAX_ACCESSOR_COUNT / 16) {
            return null;
        }
        View view = bufferView(accessor);
        if (view == null) {
            return new float[count * 16];
        }
        int base = view.offset + (int) MinimalJsonParser.asDouble(accessor.get("byteOffset"), 0);
        int stride = view.stride > 0 ? view.stride : 64;
        ByteBuffer data = view.data;
        if (!fitsInBuffer(base, count, stride, 64, data.limit())) {
            return null;
        }
        float[] out = new float[count * 16];
        for (int i = 0; i < count; i++) {
            int element = base + i * stride;
            for (int c = 0; c < 16; c++) {
                out[i * 16 + c] = data.getFloat(element + c * 4);
            }
        }
        return out;
    }

    private View bufferView(Map<String, Object> accessor) {
        if (!accessor.containsKey("bufferView")) {
            return null;
        }
        List<Object> views = list("bufferViews");
        int index = (int) MinimalJsonParser.asDouble(accessor.get("bufferView"), -1);
        if (index < 0 || index >= views.size()) {
            return null;
        }
        Map<String, Object> view = MinimalJsonParser.asMap(views.get(index));
        int bufferIndex = (int) MinimalJsonParser.asDouble(view.get("buffer"), -1);
        if (bufferIndex < 0 || bufferIndex >= buffers.size()) {
            return null;
        }
        ByteBuffer data = ByteBuffer.wrap(buffers.get(bufferIndex)).order(ByteOrder.LITTLE_ENDIAN);
        int offset = (int) MinimalJsonParser.asDouble(view.get("byteOffset"), 0);
        int stride = (int) MinimalJsonParser.asDouble(view.get("byteStride"), 0);
        return new View(data, offset, stride);
    }

    record Primitive(float[] positions, int vertexCount, float[] normals, float[] uvs, float[] joints, float[] weights,
                     int[] indices) {
    }

    private record View(ByteBuffer data, int offset, int stride) {
    }
}
