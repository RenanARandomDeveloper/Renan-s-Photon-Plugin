package net.renan.photonplugin.ui.browser.conflict;

import java.io.File;

public record ConflictResolution(Action action, File targetFile) {

    static ConflictResolution proceed(File file) {
        return new ConflictResolution(Action.PROCEED, file);
    }

    static ConflictResolution skip() {
        return new ConflictResolution(Action.SKIP, null);
    }

    static ConflictResolution cancel() {
        return new ConflictResolution(Action.CANCEL, null);
    }

    public enum Action {PROCEED, SKIP, CANCEL}
}
