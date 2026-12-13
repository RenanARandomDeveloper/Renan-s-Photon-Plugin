package net.renan.photonplugin.viewer.neo.parse.gltf;

import net.renan.photonplugin.viewer.common.json.MinimalJsonParser;
import net.renan.photonplugin.viewer.common.math.Mat4;
import net.renan.photonplugin.viewer.neo.model.skin.Skeleton;

import java.util.*;

// Builds the skeleton of a glTF: the joints of every skin, plus a "rigid" joint for each animated node that has a mesh
// but no skin, so that mesh moves as one piece. Skeleton.Builder renumbers the joints when it sorts them, so the slots
// recorded before are translated through "remap".
final class GltfRig {
    final Map<Integer, Integer> nodeSkin = new HashMap<>();
    final Map<Integer, int[]> skinJointSlots = new HashMap<>();
    final Map<Integer, Integer> nodeToSkeletonSlot = new HashMap<>();
    final Map<Integer, Integer> rigidSlotOfNode = new HashMap<>();
    private final GltfDocument doc;
    private final Map<Integer, Integer> nodeToPreSortSlot = new HashMap<>();
    int[] nodeParent;
    // Null when the document has no skins or animated rigid meshes.
    Skeleton skeleton;

    private GltfRig(GltfDocument doc) {
        this.doc = doc;
    }

    static GltfRig build(GltfDocument doc, List<Object> nodes) {
        GltfRig rig = new GltfRig(doc);
        rig.buildNodeParents(nodes);
        rig.buildSkeleton(nodes);
        return rig;
    }

    private static int rigidKey(int node, int nodeCount) {
        return nodeCount + node;
    }

    private void buildNodeParents(List<Object> nodes) {
        nodeParent = new int[nodes.size()];
        Arrays.fill(nodeParent, -1);
        for (int i = 0; i < nodes.size(); i++) {
            Map<String, Object> node = MinimalJsonParser.asMap(nodes.get(i));
            for (Object child : MinimalJsonParser.asList(node.get("children"))) {
                int childIndex = (int) MinimalJsonParser.asDouble(child, -1);
                if (childIndex >= 0 && childIndex < nodeParent.length) {
                    nodeParent[childIndex] = i;
                }
            }
        }
    }

    private void buildSkeleton(List<Object> nodes) {
        for (int i = 0; i < nodes.size(); i++) {
            Map<String, Object> node = MinimalJsonParser.asMap(nodes.get(i));
            if (node.containsKey("skin")) {
                nodeSkin.put(i, (int) MinimalJsonParser.asDouble(node.get("skin"), -1));
            }
        }
        List<Integer> rigidNodes = rigidMeshNodes(nodes);
        if (nodeSkin.isEmpty() && rigidNodes.isEmpty()) {
            return;
        }
        List<Object> skins = doc.list("skins");
        Skeleton.Builder builder = new Skeleton.Builder();
        for (Object skinObj : skins) {
            Map<String, Object> skin = MinimalJsonParser.asMap(skinObj);
            for (Object jointObj : MinimalJsonParser.asList(skin.get("joints"))) {
                addJointChain(builder, (int) MinimalJsonParser.asDouble(jointObj, -1), nodes);
            }
        }

        float[] identity = {0, 0, 0, 0, 0, 0, 1, 1, 1, 1};
        for (int node : rigidNodes) {
            addJointChain(builder, node, nodes);
            builder.joint(rigidKey(node, nodes.size()), node, "rigid" + node, identity, 0);
        }
        if (builder.jointCount() == 0) {
            return;
        }
        Skeleton[] out = new Skeleton[1];
        int[] remap = builder.sortInto(out);
        skeleton = out[0];
        for (Map.Entry<Integer, Integer> entry : nodeToPreSortSlot.entrySet()) {
            nodeToSkeletonSlot.put(entry.getKey(), remap[entry.getValue()]);
        }
        for (int node : rigidNodes) {
            int key = builder.slot(rigidKey(node, nodes.size()));
            if (key >= 0) {
                rigidSlotOfNode.put(node, remap[key]);
            }
        }

        for (int skinIndex = 0; skinIndex < skins.size(); skinIndex++) {
            Map<String, Object> skin = MinimalJsonParser.asMap(skins.get(skinIndex));
            List<Object> joints = MinimalJsonParser.asList(skin.get("joints"));
            int[] slots = new int[joints.size()];
            // A skin without inverse bind matrices uses the identity.
            float[] inverseBind = skin.containsKey("inverseBindMatrices")
                    ? doc.readAccessorMat4((int) MinimalJsonParser.asDouble(skin.get("inverseBindMatrices"), -1), joints.size())
                    : null;
            for (int j = 0; j < joints.size(); j++) {
                int nodeIndex = (int) MinimalJsonParser.asDouble(joints.get(j), -1);
                int key = builder.slot(nodeIndex);
                int slot = key < 0 ? -1 : remap[key];
                slots[j] = slot;
                if (slot >= 0) {
                    Mat4 inv = inverseBind != null ? Mat4.fromColumnMajor(Arrays.copyOfRange(inverseBind, j * 16, j * 16 + 16))
                            : Mat4.identity();
                    skeleton.setInverseBind(slot, inv);
                }
            }
            skinJointSlots.put(skinIndex, slots);
        }
    }

    private List<Integer> rigidMeshNodes(List<Object> nodes) {
        Set<Integer> animated = new HashSet<>();
        for (Object animationObj : doc.list("animations")) {
            for (Object channelObj : MinimalJsonParser.asList(MinimalJsonParser.asMap(animationObj).get("channels"))) {
                Map<String, Object> target = MinimalJsonParser.asMap(MinimalJsonParser.asMap(channelObj).get("target"));
                String path = MinimalJsonParser.asString(target.get("path"), "");
                if (target.containsKey("node")
                        && (path.equals("translation") || path.equals("rotation") || path.equals("scale"))) {
                    animated.add((int) MinimalJsonParser.asDouble(target.get("node"), -1));
                }
            }
        }
        List<Integer> rigid = new ArrayList<>();
        if (animated.isEmpty()) {
            return rigid;
        }
        for (int i = 0; i < nodes.size(); i++) {
            Map<String, Object> node = MinimalJsonParser.asMap(nodes.get(i));
            if (!node.containsKey("mesh") || node.containsKey("skin")) {
                continue;
            }
            int cursor = i;
            for (int depth = 0; cursor >= 0 && depth <= GltfDocument.MAX_NODE_DEPTH; depth++) {
                if (animated.contains(cursor)) {
                    rigid.add(i);
                    break;
                }
                cursor = nodeParent[cursor];
            }
        }
        return rigid;
    }

    // Adds the node and the ancestors that are not joints yet, up to the first one that is, so every joint is connected
    // to its parent.
    private void addJointChain(Skeleton.Builder builder, int nodeIndex, List<Object> nodes) {
        List<Integer> chain = new ArrayList<>();
        int cursor = nodeIndex;
        int guard = 0;
        while (cursor >= 0 && cursor < nodes.size() && !builder.has(cursor) && guard++ < GltfDocument.MAX_NODE_DEPTH) {
            chain.add(cursor);
            cursor = nodeParent[cursor];
        }
        int parentKey = cursor >= 0 && builder.has(cursor) ? cursor : -1;
        for (int i = chain.size() - 1; i >= 0; i--) {
            int key = chain.get(i);
            Map<String, Object> node = MinimalJsonParser.asMap(nodes.get(key));
            float[] trs = GltfMath.nodeTrs(node);
            builder.joint(key, parentKey, MinimalJsonParser.asString(node.get("name"), "node" + key), trs, 0);
            nodeToPreSortSlot.put(key, builder.slot(key));
            parentKey = key;
        }
    }
}
