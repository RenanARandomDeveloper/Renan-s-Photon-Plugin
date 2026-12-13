package net.renan.photonplugin.viewer.neo.model.skin;

import net.renan.photonplugin.viewer.common.math.Vec3;

import java.util.List;

public record SkinnedModel(List<Triangle> triangles, Skeleton skeleton, List<AnimationClip> clips) {
    public static final SkinnedModel EMPTY = new SkinnedModel(List.of(), null, List.of());

    public boolean isAnimated() {
        return skeleton != null && skeleton.jointCount() > 0 && !clips.isEmpty();
    }

    public AnimationClip clip(String name) {
        for (AnimationClip clip : clips) {
            if (clip.name().equals(name)) {
                return clip;
            }
        }
        return null;
    }

    public AnimationClip clipAt(int index) {
        if (clips.isEmpty()) {
            return null;
        }
        return clips.get(Math.max(0, Math.min(index, clips.size() - 1)));
    }

    public record Vertex(Vec3 position, Vec3 normal, float u, float v, int[] joints, float[] weights) {
    }

    // submesh: the glTF primitive it came from, in file order (the mesh shape's single-material option reads it)
    public record Triangle(Vertex a, Vertex b, Vertex c, int submesh) {
        public Triangle(Vertex a, Vertex b, Vertex c) {
            this(a, b, c, 0);
        }
    }
}
