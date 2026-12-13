package net.renan.photonplugin.viewer.neo.instance;

import net.renan.photonplugin.viewer.common.nbt.NbtTag;

import java.util.*;

// Expands FX instances (fx_instance objects, which place another effect) into plain objects before the scene is parsed.
// What an instance places gets new ids, so the same effect can be placed many times, and the instance's saved changes
// (modified, removed and added objects) are applied on top.
public final class InstanceBaker {
    public static final Missing MISSING = new Missing();

    private InstanceBaker() {
    }

    public static boolean hasInstances(NbtTag.CompoundTag fxData) {
        for (NbtTag.CompoundTag object : InstanceTags.objects(fxData)) {
            if (InstanceTags.isInstance(object)) {
                return true;
            }
        }
        return false;
    }

    public static Set<ResourceId> directSources(NbtTag.CompoundTag fxData) {
        Set<ResourceId> out = new LinkedHashSet<>();
        for (NbtTag.CompoundTag object : InstanceTags.objects(fxData)) {
            if (InstanceTags.isInstance(object)) {
                ResourceId fx = InstanceTags.fx(object);
                if (fx != null) {
                    out.add(fx);
                }
            }
        }
        return out;
    }

    // Expands the instances (effects inside effects) of fxData using the given templates, without changing the
    // original; lenient is passed on to applying the patches (NbtPatch.apply).
    public static Result bake(NbtTag.CompoundTag fxData, Templates templates, boolean lenient) {
        return new Bake(fxData, templates, lenient).run();
    }

    public static Result bake(NbtTag.CompoundTag fxData, Templates templates) {
        return bake(fxData, templates, false);
    }

    static String describe(List<ResourceId> cycle) {
        StringBuilder out = new StringBuilder();
        for (ResourceId id : cycle) {
            if (out.length() > 0) {
                out.append(" -> ");
            }
            out.append(id);
        }
        return out.toString();
    }

    // PLACED: expanded. MISSING: the source effect could not be read. CYCLIC: it would place itself. BROKEN: the
    // instance has no id or no source. In all but the first, the instance is kept as saved.
    public enum Status {
        PLACED,
        MISSING,

        CYCLIC,

        BROKEN
    }

    public sealed interface Lookup permits Found, Missing, Cyclic {
    }

    @FunctionalInterface
    public interface Templates {
        Lookup lookup(ResourceId id);
    }

    public record Found(InstanceTemplate template) implements Lookup {
    }

    public record Missing() implements Lookup {
    }

    public record Cyclic(List<ResourceId> cycle) implements Lookup {
    }

    public record Placement(UUID instance, ResourceId fx, Status status, InstanceTemplate template,
                            InstanceRecord unused, Map<UUID, List<NbtPatch.Change>> applied) {
    }

    public record Result(NbtTag.CompoundTag fxData, Map<UUID, Placement> placements, Set<ResourceId> dependencies,
                         List<String> problems) {
    }

    private static final class Bake {
        private final NbtTag.CompoundTag fxData;
        private final Templates templates;
        private final boolean lenient;
        private final List<NbtTag.CompoundTag> outer = new ArrayList<>();
        private final Map<UUID, NbtTag.CompoundTag> outerById = new HashMap<>();
        private final Map<UUID, List<NbtTag.CompoundTag>> placedAfter = new HashMap<>();
        private final Map<UUID, Placement> placements = new LinkedHashMap<>();
        private final Set<ResourceId> dependencies = new LinkedHashSet<>();
        private final List<String> problems = new ArrayList<>();
        private final Set<UUID> taken = new HashSet<>();

        Bake(NbtTag.CompoundTag fxData, Templates templates, boolean lenient) {
            this.fxData = fxData;
            this.templates = templates;
            this.lenient = lenient;
        }

        // Template ids that are left out because it, or one of its ancestors, is in removedTops; walks up the parents
        // with a depth limit so it does not loop in a broken hierarchy.
        private static Set<UUID> dropped(InstanceTemplate template, Set<UUID> removedTops) {
            Set<UUID> dropped = new HashSet<>();
            if (removedTops.isEmpty()) {
                return dropped;
            }
            for (UUID id : template.ids()) {
                UUID at = id;

                for (int depth = 0; depth <= template.ids().size() && !InstanceIds.ROOT.equals(at); depth++) {
                    if (removedTops.contains(at)) {
                        dropped.add(id);
                        break;
                    }
                    at = template.parent(at);
                }
            }
            return dropped;
        }

        // Works on a copy of the objects: instantiates each instance object and rebuilds the list, placing the created
        // objects right after the object that originated them. Returns the expanded NBT, the placements, the
        // dependencies and the problems found.
        Result run() {
            for (NbtTag.CompoundTag object : InstanceTags.objects(fxData)) {
                NbtTag.CompoundTag copy = Nbt.copy(object);
                outer.add(copy);
                UUID id = InstanceTags.id(copy);
                if (id != null) {
                    outerById.putIfAbsent(id, copy);
                    taken.add(id);
                }
            }
            for (NbtTag.CompoundTag object : outer) {
                if (InstanceTags.isInstance(object)) {
                    instance(object);
                }
            }
            NbtTag.ListTag list = Nbt.list();
            for (NbtTag.CompoundTag object : outer) {
                list.items().add(object);
                UUID id = InstanceTags.id(object);
                List<NbtTag.CompoundTag> placed = id == null ? null : placedAfter.remove(id);
                if (placed != null) {
                    list.items().addAll(placed);
                }
            }
            Map<String, NbtTag> baked = InstanceTags.entriesCopy(fxData);
            baked.put(InstanceTags.OBJECTS, list);
            return new Result(new NbtTag.CompoundTag(baked), Collections.unmodifiableMap(placements),
                    Collections.unmodifiableSet(dependencies), List.copyOf(problems));
        }

        private void instance(NbtTag.CompoundTag object) {
            NbtTag.CompoundTag data = InstanceTags.data(object);
            UUID id = InstanceTags.id(object);
            ResourceId fx = InstanceTags.fx(object);
            NbtTag.CompoundTag saved = data.get(InstanceTags.OVERRIDES) instanceof NbtTag.CompoundTag overrides
                    ? Nbt.copy(overrides) : null;

            // The changes become a record and the instance's own timeline is dropped; place() puts the template's
            // timeline in its place.
            data.entries().remove(InstanceTags.OVERRIDES);
            data.entries().remove(InstanceTags.TIMELINE);
            if (id == null || fx == null) {
                problems.add("FX instance '%s' has no %s, so nothing is placed".formatted(
                        InstanceTags.name(object), id == null ? "id" : "source"));
                if (id != null) {
                    placements.put(id, new Placement(id, fx, Status.BROKEN, null, InstanceRecord.EMPTY, Map.of()));
                }
                return;
            }
            if (placements.containsKey(id)) {
                problems.add("FX instance '%s' (%s) is saved twice; the second copy places nothing"
                        .formatted(InstanceTags.name(object), id));
                return;
            }
            dependencies.add(fx);
            InstanceRecord record = InstanceRecord.read(saved);
            switch (templates.lookup(fx)) {
                case Found(InstanceTemplate template) -> {
                    dependencies.addAll(template.dependencies());
                    place(object, id, fx, template, record);
                }
                case Missing ignored -> {
                    problems.add("FX instance '%s' places %s, which could not be read; it is kept as saved"
                            .formatted(InstanceTags.name(object), fx));
                    placements.put(id, new Placement(id, fx, Status.MISSING, null, record, Map.of()));
                }
                case Cyclic(List<ResourceId> cycle) -> {
                    problems.add("FX instance '%s' places %s, which would place itself (%s); it is kept as saved"
                            .formatted(InstanceTags.name(object), fx, describe(cycle)));
                    placements.put(id, new Placement(id, fx, Status.CYCLIC, null, record, Map.of()));
                }
            }
        }

        private void place(NbtTag.CompoundTag object, UUID instance, ResourceId fx, InstanceTemplate template,
                           InstanceRecord record) {
            InstanceIds.Remapper remapper = new InstanceIds.Remapper(template.idMap(instance));
            Set<UUID> removedTops = new LinkedHashSet<>(record.removed());
            Set<UUID> dropped = dropped(template, removedTops);

            List<UUID> unusedRemoved = new ArrayList<>();
            for (UUID removed : removedTops) {
                if (!template.contains(removed)) {
                    unusedRemoved.add(removed);
                }
            }
            // Changes that no longer fit (the object is gone, was removed with its parent, or the path is not
            // overridable) are not applied; they stay in the placement's "unused" record.
            Map<UUID, List<InstanceRecord.Modification>> byTarget = new LinkedHashMap<>();
            List<InstanceRecord.Modification> unusedModified = new ArrayList<>();
            for (InstanceRecord.Modification modification : record.modified()) {
                NbtTag.CompoundTag target = template.object(modification.target());
                if (target == null || dropped.contains(modification.target())
                        || !InstanceDiffRules.of(InstanceTags.type(target)).accepts(modification.change().path())) {
                    unusedModified.add(modification);
                } else {
                    byTarget.computeIfAbsent(modification.target(), key -> new ArrayList<>()).add(modification);
                }
            }
            List<InstanceRecord.Added> unusedAdded = new ArrayList<>();
            Map<UUID, List<UUID>> anchored = anchors(template, instance, dropped, record, unusedAdded);

            List<NbtTag.CompoundTag> placed = new ArrayList<>();
            Map<UUID, List<NbtPatch.Change>> applied = new HashMap<>();
            for (NbtTag.CompoundTag source : template.objects()) {
                UUID sourceId = InstanceTags.id(source);
                if (sourceId == null || dropped.contains(sourceId) || template.object(sourceId) != source) {
                    continue;
                }
                NbtTag.CompoundTag copy = remapper.apply(source);
                List<InstanceRecord.Modification> modifications = byTarget.get(sourceId);
                if (modifications != null) {
                    List<NbtPatch.Change> changes = new ArrayList<>();
                    for (InstanceRecord.Modification modification : modifications) {
                        changes.add(modification.change());
                    }
                    NbtPatch.Result result = NbtPatch.apply(InstanceTags.data(copy), changes, lenient);
                    copy.entries().put(InstanceTags.DATA, result.tag());
                    List<NbtPatch.Change> took = new ArrayList<>();
                    for (InstanceRecord.Modification modification : modifications) {
                        if (result.unused().contains(modification.change())) {
                            unusedModified.add(modification);
                        } else {
                            took.add(modification.change());
                        }
                    }
                    if (!took.isEmpty()) {
                        applied.put(sourceId, took);
                    }
                }

                // The top objects hang under the instance object; the others under their placed parent.
                UUID parent = template.parent(sourceId);
                InstanceTags.setParent(copy, InstanceIds.ROOT.equals(parent) ? instance : InstanceIds.xor(instance, parent));
                List<UUID> children = new ArrayList<>();
                for (UUID child : template.children(sourceId)) {
                    if (!dropped.contains(child)) {
                        children.add(InstanceIds.xor(instance, child));
                    }
                }
                // Objects of the outer effect that were hung under this one are added as children too.
                children.addAll(anchored.getOrDefault(sourceId, List.of()));
                InstanceTags.setChildren(copy, children);
                UUID placedId = InstanceIds.xor(instance, sourceId);
                if (!taken.add(placedId)) {
                    problems.add("FX instance '%s' places an object whose id %s is already used".formatted(
                            InstanceTags.name(object), placedId));
                }
                placed.add(copy);
            }

            NbtTag.CompoundTag data = InstanceTags.data(object);
            if (template.timeline() != null) {
                data.entries().put(InstanceTags.TIMELINE,
                        new InstanceIds.Remapper(template.idMap(instance), true).apply(template.timeline()));
            }
            List<UUID> tops = new ArrayList<>();
            for (UUID top : template.children(InstanceIds.ROOT)) {
                if (!dropped.contains(top)) {
                    tops.add(InstanceIds.xor(instance, top));
                }
            }
            tops.addAll(anchored.getOrDefault(InstanceIds.ROOT, List.of()));
            // Children the instance already had in the outer effect stay under it.
            for (UUID child : InstanceTags.children(object)) {
                if (!tops.contains(child) && outerById.containsKey(child)) {
                    tops.add(child);
                }
            }
            InstanceTags.setChildren(object, tops);

            placedAfter.put(instance, placed);
            placements.put(instance, new Placement(instance, fx, Status.PLACED, template,
                    new InstanceRecord(unusedModified, unusedRemoved, unusedAdded), Map.copyOf(applied)));
        }

        // Objects of the outer effect that were hung under a placed object stay in the outer effect and are only given
        // a new parent. If that object is no longer placed, they move under the instance.
        private Map<UUID, List<UUID>> anchors(InstanceTemplate template, UUID instance, Set<UUID> dropped,
                                              InstanceRecord record, List<InstanceRecord.Added> unused) {
            Map<UUID, List<UUID>> out = new HashMap<>();
            for (InstanceRecord.Added added : record.added()) {
                NbtTag.CompoundTag child = outerById.get(added.object());
                if (child == null) {
                    continue;
                }
                UUID target = added.target();
                if (!InstanceIds.ROOT.equals(target) && (!template.contains(target) || dropped.contains(target))) {
                    problems.add("'%s' hung under an object its FX instance no longer places; it moves under the instance"
                            .formatted(InstanceTags.name(child)));
                    if (!template.contains(target)) {
                        unused.add(added);
                    }
                    target = InstanceIds.ROOT;
                }
                InstanceTags.setParent(child, InstanceIds.ROOT.equals(target) ? instance : InstanceIds.xor(instance, target));
                List<UUID> children = out.computeIfAbsent(target, key -> new ArrayList<>());
                if (!children.contains(added.object())) {
                    children.add(added.object());
                }
            }
            return out;
        }
    }
}
