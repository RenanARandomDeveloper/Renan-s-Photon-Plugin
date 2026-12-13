package net.renan.photonplugin.viewer.neo.parse.gltf;

import net.renan.photonplugin.viewer.common.json.MinimalJsonParser;
import net.renan.photonplugin.viewer.neo.model.skin.AnimationClip;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

final class GltfClips {
    private GltfClips() {
    }

    // Each glTF animation becomes a clip. Channels are skipped when they target something that is not translation,
    // rotation or scale (morph weights, for instance), or a node that is not in the skeleton.
    static List<AnimationClip> read(GltfDocument doc, Map<Integer, Integer> nodeToSkeletonSlot) {
        List<AnimationClip> clips = new ArrayList<>();
        List<Object> animations = doc.list("animations");
        for (int a = 0; a < animations.size(); a++) {
            Map<String, Object> animation = MinimalJsonParser.asMap(animations.get(a));
            List<Object> samplers = MinimalJsonParser.asList(animation.get("samplers"));
            List<AnimationClip.Channel> channels = new ArrayList<>();
            for (Object channelObj : MinimalJsonParser.asList(animation.get("channels"))) {
                Map<String, Object> channel = MinimalJsonParser.asMap(channelObj);
                Map<String, Object> target = MinimalJsonParser.asMap(channel.get("target"));
                if (!target.containsKey("node")) {
                    continue;
                }
                int nodeIndex = (int) MinimalJsonParser.asDouble(target.get("node"), -1);
                AnimationClip.Path path = switch (MinimalJsonParser.asString(target.get("path"), "")) {
                    case "translation" -> AnimationClip.Path.TRANSLATION;
                    case "rotation" -> AnimationClip.Path.ROTATION;
                    case "scale" -> AnimationClip.Path.SCALE;
                    default -> null;
                };
                if (path == null || nodeIndex < 0) {
                    continue;
                }
                int samplerIndex = (int) MinimalJsonParser.asDouble(channel.get("sampler"), -1);
                if (samplerIndex < 0 || samplerIndex >= samplers.size()) {
                    continue;
                }
                Map<String, Object> sampler = MinimalJsonParser.asMap(samplers.get(samplerIndex));
                float[] times = doc.readAccessor((int) MinimalJsonParser.asDouble(sampler.get("input"), -1), 1);
                float[] values = doc.readAccessor((int) MinimalJsonParser.asDouble(sampler.get("output"), -1),
                        path.components);
                if (times == null || values == null) {
                    continue;
                }
                AnimationClip.Interpolation interpolation = switch (
                        MinimalJsonParser.asString(sampler.get("interpolation"), "LINEAR")) {
                    case "STEP" -> AnimationClip.Interpolation.STEP;
                    case "CUBICSPLINE" -> AnimationClip.Interpolation.CUBICSPLINE;
                    default -> AnimationClip.Interpolation.LINEAR;
                };
                int slot = nodeToSkeletonSlot.getOrDefault(nodeIndex, -1);
                if (slot < 0) {
                    continue;
                }
                channels.add(new AnimationClip.Channel(slot, path, interpolation, times, values));
            }
            if (!channels.isEmpty()) {
                clips.add(new AnimationClip(MinimalJsonParser.asString(animation.get("name"), "clip" + a), channels));
            }
        }
        return clips;
    }
}
