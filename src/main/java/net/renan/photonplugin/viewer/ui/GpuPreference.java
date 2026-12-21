package net.renan.photonplugin.viewer.ui;

import net.mcreator.preferences.PreferencesManager;

// MCreator's "use GPU acceleration" preference (Blockly section): when it is off, MCreator starts Chromium with
// --disable-gpu and SwiftShader, so every page has software WebGL. MCreator reads it once, when Chromium starts, so a
// change made in this session only takes effect after a restart; reading it live can therefore be wrong for one session,
// in the safe direction when it is turned off (the viewer uses the CPU renderer) and without effect when turned on (the
// check that follows still rejects software WebGL).
final class GpuPreference {
    private GpuPreference() {
    }

    // False only when the preference exists and is off. Where it cannot be read (an MCreator without that setting, or
    // preferences not loaded yet) the answer is true: the check of Chromium itself decides.
    static boolean enabled() {
        try {
            return PreferencesManager.PREFERENCES.blockly.useGPUAcceleration.get();
        } catch (RuntimeException | LinkageError unreadable) {
            return true;
        }
    }
}
