package net.renan.photonplugin.viewer.neo.model.scene;

import java.util.List;

public sealed interface ModelSource {
    record Obj(String modelLocation, boolean flipV) implements ModelSource {
    }

    record Gltf(String modelLocation, boolean flipV) implements ModelSource {
    }

    record Json(String modelLocation) implements ModelSource {
    }

    record Library(String resourcePath) implements ModelSource {
    }

    record Unsupported(String kind) implements ModelSource {
    }

    record AnimatedGltf(String modelLocation, boolean flipV, String animation, float speed, boolean loop,
                        boolean perParticlePhase, PhaseSource phaseSource, List<String> animationFiles, int frames,
                        boolean interpolate) implements ModelSource {
        public enum PhaseSource {RANDOM, LIFETIME}
    }
}
