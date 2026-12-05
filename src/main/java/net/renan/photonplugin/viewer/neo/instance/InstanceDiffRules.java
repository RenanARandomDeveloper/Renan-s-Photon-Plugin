package net.renan.photonplugin.viewer.neo.instance;

import java.util.List;
import java.util.Set;

public final class InstanceDiffRules {
    private static final Set<List<String>> STRUCTURE = Set.of(
            List.of(InstanceTags.TRANSFORM, InstanceTags.ID),
            List.of(InstanceTags.TRANSFORM, InstanceTags.PARENT),
            List.of(InstanceTags.TRANSFORM, InstanceTags.CHILDREN),
            List.of(InstanceTags.VERSION));

    private static final Set<List<String>> NESTED_INSTANCE = Set.of(
            List.of(InstanceTags.FX),
            List.of(InstanceTags.OVERRIDES),
            List.of(InstanceTags.TIMELINE));

    private final boolean instance;

    private InstanceDiffRules(String type) {
        this.instance = InstanceTags.INSTANCE_TYPE.equals(type);
    }

    public static InstanceDiffRules of(String type) {
        return new InstanceDiffRules(type);
    }

    public boolean excluded(List<String> path) {
        return STRUCTURE.contains(path) || instance && NESTED_INSTANCE.contains(path);
    }

    public boolean accepts(List<String> path) {
        for (int i = 1; i <= path.size(); i++) {
            if (excluded(path.subList(0, i))) {
                return false;
            }
        }
        for (List<String> structure : STRUCTURE) {
            if (structure.size() > path.size() && structure.subList(0, path.size()).equals(path)) {
                return false;
            }
        }
        return true;
    }
}
