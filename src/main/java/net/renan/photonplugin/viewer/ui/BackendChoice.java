package net.renan.photonplugin.viewer.ui;

// What a viewer that opens now does about its renderer: draw with the CPU (the reason is logged), start from a Chromium
// check that nobody has made yet (the viewer stays on the CPU until the check ends), or open a Chromium surface.
// software: the page may draw with software WebGL (SwiftShader), which only the "chromium" setting accepts.
sealed interface BackendChoice {
    String PROPERTY = "photonplugin.preview.renderer";
    String CPU = "cpu";
    String CHROMIUM = "chromium";

    // renderer: the value of the renderer JVM property (cpu, chromium or auto). hasChromium: this MCreator embeds it.
    // gpuAcceleration: MCreator's own preference, which decides whether its Chromium has a GPU or only software WebGL.
    // Software WebGL is slower than the CPU renderer, so with the preference off there is nothing to find out and the
    // check that would reject it is not started.
    static BackendChoice of(String renderer, boolean hasChromium, boolean gpuAcceleration, Verdict verdict) {
        if (verdict instanceof Verdict.Unusable(String reason)) {
            return new UseCpu(reason);
        }
        if (renderer.equals(CPU)) {
            return new UseCpu("as set by -D" + PROPERTY + "=cpu");
        }
        if (!hasChromium) {
            return new UseCpu("this MCreator version has no Chromium (2026.1 or later has)");
        }
        boolean software = renderer.equals(CHROMIUM);
        if (verdict instanceof Verdict.Pending) {
            return !software && !gpuAcceleration
                    ? new UseCpu("MCreator's GPU acceleration preference is off, which leaves its Chromium with software WebGL")
                    : new Check(software);
        }
        return new Open(software);
    }

    record UseCpu(String reason) implements BackendChoice {
    }

    record Check(boolean software) implements BackendChoice {
    }

    record Open(boolean software) implements BackendChoice {
    }
}
