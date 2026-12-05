package net.renan.photonplugin.viewer.neo.model.setting;

import java.util.List;

public record SubEmittersSetting(boolean enable, List<SubEmitterDef> emitters) {
    public static final SubEmittersSetting DISABLED = new SubEmittersSetting(false, List.of());
}
