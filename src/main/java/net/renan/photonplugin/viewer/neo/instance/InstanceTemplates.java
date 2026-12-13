package net.renan.photonplugin.viewer.neo.instance;

import net.renan.photonplugin.viewer.common.nbt.NbtTag;

import java.util.*;

// Caches the baked template of every effect that is placed somewhere, and which effects depend on which, so changing
// one only drops the templates that use it. The effects being baked are on a stack, which is how a cycle is found.
public final class InstanceTemplates implements InstanceBaker.Templates {
    private final Source source;
    private final Canonicalizer canonicalizer;
    private final Reporter reporter;
    private final boolean lenient;
    private final Map<ResourceId, InstanceTemplate> cache = new HashMap<>();
    private final Map<ResourceId, Set<ResourceId>> dependents = new HashMap<>();
    private final List<ResourceId> baking = new ArrayList<>();
    private final Set<ResourceId> onCycle = new HashSet<>();
    private final Set<String> reported = new HashSet<>();

    public InstanceTemplates(Source source, Canonicalizer canonicalizer, Reporter reporter) {
        this(source, canonicalizer, reporter, false);
    }

    public InstanceTemplates(Source source, Canonicalizer canonicalizer, Reporter reporter, boolean lenient) {
        this.source = source;
        this.canonicalizer = canonicalizer;
        this.reporter = reporter;
        this.lenient = lenient;
    }

    @Override
    public synchronized InstanceBaker.Lookup lookup(ResourceId id) {
        int at = baking.indexOf(id);
        if (at >= 0) {
            List<ResourceId> cycle = new ArrayList<>(baking.subList(at, baking.size()));
            onCycle.addAll(cycle);
            cycle.add(id);
            return new InstanceBaker.Cyclic(List.copyOf(cycle));
        }
        // A cached template can still close a cycle: it does if it depends on an effect that is being baked now.
        InstanceTemplate cached = cache.get(id);
        if (cached != null) {
            for (int i = 0; i < baking.size(); i++) {
                if (cached.dependencies().contains(baking.get(i))) {
                    List<ResourceId> cycle = new ArrayList<>(baking.subList(i, baking.size()));
                    onCycle.addAll(cycle);
                    cycle.add(id);
                    cycle.add(baking.get(i));
                    return new InstanceBaker.Cyclic(List.copyOf(cycle));
                }
            }
            return new InstanceBaker.Found(cached);
        }
        NbtTag.CompoundTag raw = source.read(id);
        if (raw == null) {
            return InstanceBaker.MISSING;
        }
        baking.add(id);
        InstanceBaker.Result baked;
        try {
            baked = InstanceBaker.bake(raw, this, lenient);
        } finally {
            baking.remove(baking.size() - 1);
        }
        baked.problems().forEach(problem -> report(id + ": " + problem));
        noteDependencies(id, InstanceBaker.directSources(raw));
        List<NbtTag.CompoundTag> objects = new ArrayList<>();
        for (NbtTag.CompoundTag object : InstanceTags.objects(baked.fxData())) {
            objects.add(canonicalizer.apply(object));
        }
        NbtTag.CompoundTag timeline = raw.get(InstanceTags.TIMELINE) instanceof NbtTag.CompoundTag t ? Nbt.copy(t) : null;
        InstanceTemplate template = new InstanceTemplate(id, objects, timeline, baked.dependencies());
        // A template that took part in a cycle is not cached, because what it holds depends on where the cycle was
        // entered.
        if (!onCycle.remove(id)) {
            cache.put(id, template);
        }
        return new InstanceBaker.Found(template);
    }

    // Bakes the effect being parsed itself: its own id goes on the stack, so an effect that places itself is a cycle.
    public synchronized InstanceBaker.Result bake(Collection<ResourceId> as, NbtTag.CompoundTag fxData) {
        List<ResourceId> pushed = new ArrayList<>();
        for (ResourceId id : as) {
            if (!baking.contains(id)) {
                baking.add(id);
                pushed.add(id);
            }
        }
        try {
            return InstanceBaker.bake(fxData, this, lenient);
        } finally {
            baking.removeAll(pushed);
            pushed.forEach(onCycle::remove);
            for (ResourceId id : as) {
                noteDependencies(id, InstanceBaker.directSources(fxData));
            }
        }
    }

    public synchronized void noteDependencies(ResourceId dependent, Collection<ResourceId> sources) {
        for (ResourceId placed : sources) {
            dependents.computeIfAbsent(placed, key -> new LinkedHashSet<>()).add(dependent);
        }
    }

    // Drops the templates of these effects and of every effect that places them, directly or not, and returns them all.
    public synchronized Set<ResourceId> invalidate(Collection<ResourceId> ids) {
        Set<ResourceId> closure = new LinkedHashSet<>();
        ArrayDeque<ResourceId> queue = new ArrayDeque<>(ids);
        while (!queue.isEmpty()) {
            ResourceId id = queue.poll();
            if (closure.add(id)) {
                queue.addAll(dependents.getOrDefault(id, Set.of()));
            }
        }
        closure.forEach(cache::remove);
        return closure;
    }

    public synchronized void clear() {
        cache.clear();
        dependents.clear();
        reported.clear();
    }

    public synchronized InstanceTemplate cached(ResourceId id) {
        return cache.get(id);
    }

    private void report(String problem) {
        if (reported.add(problem)) {
            reporter.report(problem);
        }
    }

    @FunctionalInterface
    public interface Source {
        NbtTag.CompoundTag read(ResourceId id);
    }

    @FunctionalInterface
    public interface Canonicalizer {
        NbtTag.CompoundTag apply(NbtTag.CompoundTag object);
    }

    @FunctionalInterface
    public interface Reporter {
        void report(String problem);
    }
}
