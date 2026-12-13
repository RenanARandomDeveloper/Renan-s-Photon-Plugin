package net.renan.photonplugin.viewer.neo.model.setting;

import java.util.List;

// Photon's Triggers module: tests every particle against explicit scene colliders (by object id) and kills or
// reports it as it is inside, outside, enters or exits them. Callback only matters to game code, so the preview treats
// it like Ignore; Kill and the sub-emitters' Trigger Enter / Trigger Exit events are what shows.
public record TriggersSetting(boolean enable, List<String> colliders, Action inside, Action outside, Action enter,
                              Action exit, float radiusScale) {
    public static final TriggersSetting DISABLED = new TriggersSetting(false, List.of(), Action.KILL, Action.IGNORE,
            Action.IGNORE, Action.IGNORE, 1f);

    public boolean hasActiveActions() {
        return inside != Action.IGNORE || outside != Action.IGNORE || enter != Action.IGNORE || exit != Action.IGNORE;
    }

    // a non-finite or negative scale counts as 0, like the runtime value does
    public float effectiveRadiusScale() {
        return Float.isFinite(radiusScale) && radiusScale > 0f ? radiusScale : 0f;
    }

    public TriggersSetting with(Boolean newEnable, Float newRadiusScale) {
        return new TriggersSetting(newEnable != null ? newEnable : enable, colliders, inside, outside, enter, exit,
                newRadiusScale != null ? newRadiusScale : radiusScale);
    }

    public enum Action {IGNORE, CALLBACK, KILL}
}
