package net.renan.photonplugin.viewer.neo.model.scene;

import net.renan.photonplugin.viewer.neo.model.object.FxObject;
import net.renan.photonplugin.viewer.neo.model.timeline.Timeline;

import java.util.List;

public record FxScene(int version, List<FxObject> objects, Timeline timeline) {
    public FxScene(int version, List<FxObject> objects) {
        this(version, objects, new Timeline());
    }
}
