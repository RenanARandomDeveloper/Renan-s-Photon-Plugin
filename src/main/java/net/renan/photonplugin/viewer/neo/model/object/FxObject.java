package net.renan.photonplugin.viewer.neo.model.object;

import net.renan.photonplugin.viewer.neo.model.scene.Transform;

public record FxObject(String id, String name, String parentId, Transform transform, FxObjectData data,
                       boolean enabled) {
    public FxObject(String id, String name, String parentId, Transform transform, FxObjectData data) {
        this(id, name, parentId, transform, data, true);
    }
}
