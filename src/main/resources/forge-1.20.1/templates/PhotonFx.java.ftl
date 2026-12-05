package ${package}.photon_plugin;

import com.lowdragmc.photon.client.fx.BlockEffect;
import com.lowdragmc.photon.client.fx.EntityEffect;
import com.lowdragmc.photon.client.fx.FX;
import com.lowdragmc.photon.client.fx.FXEffect;
import com.lowdragmc.photon.client.fx.FXHelper;
import com.lowdragmc.photon.command.EffectCommand;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.joml.Quaternionf;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.stream.Stream;

public final class PhotonFx {

    public static final int SYNC_DELAY = 1;

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Set<String> WARNED = ConcurrentHashMap.newKeySet();

    private PhotonFx() {
    }

    public static void warnOnce(String message, Object... args) {
        if (WARNED.size() >= 256) WARNED.clear();
        if (WARNED.add(message + Arrays.toString(args))) LOGGER.warn(message, args);
    }

    public static void guarded(String what, Runnable task) {
        try {
            task.run();
        } catch (RuntimeException | LinkageError e) {
            LOGGER.error("FX {} failed", what, e);
        }
    }

    public static boolean blank(String name) {
        return name == null || name.isBlank();
    }

    public static ResourceLocation id(String name) {
        if (blank(name)) return null;
        var n = name.strip();
        return ResourceLocation.tryParse(n.indexOf(':') < 0 ? "photon:" + n : n);
    }

    public static boolean invalid(String name) {
        if (blank(name) || id(name) != null) return false;
        warnOnce("Invalid FX name '{}': use 'name' or 'namespace:path'", name);
        return true;
    }

    public static <T> List<T> listOf(T value) {
        return value == null ? List.of() : List.of(value);
    }

    public static <T> List<T> nonNull(List<T> list) {
        return list == null ? List.of() : list.stream().filter(Objects::nonNull).toList();
    }

    public static BlockPos immutable(BlockPos pos) {
        return pos == null ? null : pos.immutable();
    }

    public static List<BlockPos> immutableAll(List<BlockPos> positions) {
        return positions == null ? List.of() : positions.stream().filter(Objects::nonNull).map(BlockPos::immutable).toList();
    }

    private static double finite(double value, double fallback) {
        return Double.isFinite(value) ? value : fallback;
    }

    public static ServerLevel serverLevel(LevelAccessor level) {
        return level instanceof ServerLevelAccessor accessor ? accessor.getLevel() : null;
    }

    public static ChunkPos chunk(BlockPos pos) {
        return new ChunkPos(pos);
    }

    public abstract static class Named<B extends Named<B>> {
        protected String name;

        @SuppressWarnings("unchecked")
        protected final B self() {
            return (B) this;
        }

        public final B name(String name) {
            this.name = name;
            return self();
        }

        protected final ResourceLocation id() {
            return PhotonFx.id(name);
        }

        protected final boolean invalidName() {
            return invalid(name);
        }
    }

    public abstract static class Transform<B extends Transform<B>> extends Named<B> {
        protected Vec3 offset, rotation, scale;

        public final B offset(double x, double y, double z) {
            offset = new Vec3(finite(x, 0), finite(y, 0), finite(z, 0));
            return self();
        }

        public final B rotation(double x, double y, double z) {
            rotation = new Vec3(finite(x, 0), finite(y, 0), finite(z, 0));
            return self();
        }

        public final B scale(double x, double y, double z) {
            scale = new Vec3(Math.max(0, finite(x, 1)), Math.max(0, finite(y, 1)), Math.max(0, finite(z, 1)));
            return self();
        }

        protected final Patch patch(boolean hasTargets) {
            var patch = new Patch(blank(name) ? null : name.strip(), offset, rotation, scale);
            if (hasTargets && !patch.isEmpty()) return invalid(patch.name()) ? null : patch;
            warnOnce("Nothing to modify: no valid target or no offset/rotation/scale set");
            return null;
        }
    }

    public abstract static class Summon<B extends Summon<B>> extends Transform<B> {
        protected int delay;
        protected boolean forcedDeath, allowMulti;

        protected Summon() {
            offset = rotation = Vec3.ZERO;
            scale = new Vec3(1, 1, 1);
        }

        public final B delay(int delayTicks) {
            delay = Math.max(0, delayTicks);
            return self();
        }

        public final B forcedDeath(boolean forcedDeath) {
            this.forcedDeath = forcedDeath;
            return self();
        }

        public final B allowMulti(boolean allowMulti) {
            this.allowMulti = allowMulti;
            return self();
        }

        protected final ResourceLocation resolve(boolean hasTarget) {
            var id = id();
            if (id != null && hasTarget) return id;
            warnOnce("Cannot summon FX: name '{}' is missing/invalid or there is no valid target", name);
            return null;
        }

        protected final <C extends EffectCommand> C fill(C command, ResourceLocation id) {
            command.setLocation(id);
            command.setOffset(offset);
            command.setRotation(rotation);
            command.setScale(scale);
            command.setDelay(delay);
            command.setForcedDeath(forcedDeath);
            command.setAllowMulti(allowMulti);
            return command;
        }
    }

    public abstract static class Removal<B extends Removal<B>> extends Named<B> {
        protected boolean force;
        protected int delay;

        public final B force(boolean force) {
            this.force = force;
            return self();
        }

        public final B delay(int delayTicks) {
            delay = Math.max(0, delayTicks);
            return self();
        }

        protected final void onClient(Runnable task) {
            if (delay == 0) {
                Client.run(task);
            } else {
                ClientEffectScheduler.queueClientWork(delay, task);
            }
        }
    }

    public record Patch(String name, Vec3 offset, Vec3 rotation, Vec3 scale) {

        public boolean isEmpty() {
            return offset == null && rotation == null && scale == null;
        }

        public void write(FriendlyByteBuf buf) {
            buf.writeBoolean(name != null);
            if (name != null) buf.writeUtf(name);
            for (var vec : new Vec3[]{offset, rotation, scale}) {
                buf.writeBoolean(vec != null);
                if (vec != null) buf.writeDouble(vec.x).writeDouble(vec.y).writeDouble(vec.z);
            }
        }

        public static Patch read(FriendlyByteBuf buf) {
            var name = buf.readBoolean() ? buf.readUtf() : null;
            return new Patch(name, readVec(buf), readVec(buf), readVec(buf));
        }

        private static Vec3 readVec(FriendlyByteBuf buf) {
            return buf.readBoolean() ? new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()) : null;
        }
    }

    public static final class Scheduler {

        private final NavigableMap<Long, List<Runnable>> tasks = new TreeMap<>();
        private long now;

        public synchronized void schedule(int delayTicks, Runnable action) {
            if (action != null) tasks.computeIfAbsent(now + 1L + Math.max(0, delayTicks), due -> new ArrayList<>()).add(action);
        }

        public synchronized void clear() {
            tasks.clear();
        }

        public void tick() {
            var due = new ArrayList<Runnable>();
            synchronized (this) {
                now++;
                while (!tasks.isEmpty() && tasks.firstKey() <= now) due.addAll(tasks.pollFirstEntry().getValue());
            }
            due.forEach(action -> guarded("scheduled task", action));
        }
    }

    @OnlyIn(Dist.CLIENT)
    public static final class Client {

        private Client() {
        }

        public static boolean onThread() {
            return Minecraft.getInstance().isSameThread();
        }

        private static final int RESOLVE_TICKS = 20;

        private static volatile Snapshot snapshot = Snapshot.EMPTY;

        private record Snapshot(Map<Integer, Set<ResourceLocation>> entities, Map<Long, Set<ResourceLocation>> blocks) {
            private static final Snapshot EMPTY = new Snapshot(Map.of(), Map.of());
        }

        public static void run(Runnable task) {
            var minecraft = Minecraft.getInstance();
            if (minecraft.isSameThread()) {
                guarded("client task", task);
            } else {
                minecraft.execute(() -> guarded("client task", task));
            }
        }

        public static Level level() {
            return Minecraft.getInstance().level;
        }

        public static Entity entity(Entity entity) {
            if (entity == null) return null;
            var level = level();
            if (level == null) return null;
            if (entity.level() == level) return entity;
            return level.getEntity(entity.getId());
        }

        public static void resolve(List<Entity> entities, Consumer<Entity> action) {
            var level = level();
            if (level == null) return;
            var seen = new HashSet<Integer>();
            for (var entity : entities) {
                if (entity != null && seen.add(entity.getId())) resolve(level, entity, action, 0);
            }
        }

        private static void resolve(Level level, Entity entity, Consumer<Entity> action, int attempt) {
            var local = entity(entity);
            if (local != null) {
                guarded("client task", () -> action.accept(local));
                return;
            }
            if (attempt >= RESOLVE_TICKS || entity.isRemoved()) return;
            ClientEffectScheduler.queueClientWork(0, () -> {
                if (level() == level) resolve(level, entity, action, attempt + 1);
            });
        }

        public static Quaternionf quat(Vec3 degrees) {
            return new Quaternionf().rotationXYZ((float) Math.toRadians(degrees.x), (float) Math.toRadians(degrees.y), (float) Math.toRadians(degrees.z));
        }

        public static FX fx(ResourceLocation id) {
            var fx = FXHelper.getFX(id);
            if (fx == null) warnOnce("Cannot summon FX '{}': not found", id);
            return fx;
        }

        public static <E extends FXEffect> E configure(E effect, Summon<?> summon) {
            effect.setOffset(summon.offset.toVector3f());
            effect.setRotation(quat(summon.rotation));
            effect.setScale(summon.scale.toVector3f());
            effect.setDelay(summon.delay);
            effect.setForcedDeath(summon.forcedDeath);
            effect.setAllowMulti(summon.allowMulti);
            return effect;
        }

        public static <E extends FXEffect> Stream<E> live(List<E> bucket, ResourceLocation id) {
            if (bucket == null) return Stream.empty();
            return bucket.stream().filter(e -> matches(e, id) && alive(e));
        }

        public static <K, E extends FXEffect> void prune(Map<K, List<E>> cache, K key) {
            var bucket = cache.get(key);
            if (bucket == null) return;
            bucket.removeIf(e -> !alive(e));
            if (bucket.isEmpty()) cache.remove(key);
        }

        public static boolean has(Entity entity, ResourceLocation id) {
            if (entity == null) return false;
            if (onThread()) {
                var local = entity(entity);
                return local != null && live(EntityEffect.CACHE.get(local), id).findAny().isPresent();
            }
            return listed(snapshot.entities().get(entity.getId()), id);
        }

        public static boolean has(BlockPos pos, ResourceLocation id) {
            if (pos == null) return false;
            if (onThread()) return live(BlockEffect.CACHE.get(pos), id).findAny().isPresent();
            return listed(snapshot.blocks().get(pos.asLong()), id);
        }

        public static void refresh() {
            if (EntityEffect.CACHE.isEmpty() && BlockEffect.CACHE.isEmpty()) {
                snapshot = Snapshot.EMPTY;
                return;
            }
            var entities = new HashMap<Integer, Set<ResourceLocation>>();
            EntityEffect.CACHE.forEach((entity, bucket) -> collect(entities, entity.getId(), bucket));
            var blocks = new HashMap<Long, Set<ResourceLocation>>();
            BlockEffect.CACHE.forEach((pos, bucket) -> collect(blocks, pos.asLong(), bucket));
            snapshot = new Snapshot(entities, blocks);
        }

        public static void reset() {
            snapshot = Snapshot.EMPTY;
        }

        private static <K> void collect(Map<K, Set<ResourceLocation>> into, K key, List<? extends FXEffect> bucket) {
            var ids = new HashSet<ResourceLocation>();
            live(bucket, null).forEach(effect -> ids.add(effect.getFx().getFxLocation()));
            if (!ids.isEmpty()) into.put(key, ids);
        }

        private static boolean listed(Set<ResourceLocation> ids, ResourceLocation id) {
            return ids != null && (id == null ? !ids.isEmpty() : ids.contains(id));
        }

        public static <K, E extends FXEffect> int modify(Map<K, List<E>> cache, List<K> keys, Patch patch, BiConsumer<K, E> action) {
            if (invalid(patch.name())) return 0;
            var id = id(patch.name());
            int modified = 0;
            for (var key : keys) {
                for (var effect : live(cache.get(key), id).toList()) {
                    try {
                        action.accept(key, effect);
                        modified++;
                    } catch (RuntimeException e) {
                        LOGGER.error("Failed to modify FX on {}", key, e);
                    }
                }
            }
            return modified;
        }

        public static <K, E extends FXEffect> void destroy(Map<K, List<E>> cache, K key, ResourceLocation id, boolean force) {
            var bucket = cache.get(key);
            if (bucket == null) return;
            var hit = new ArrayList<E>();
            bucket.removeIf(e -> matches(e, id) && hit.add(e));
            if (bucket.isEmpty()) cache.remove(key);
            for (var effect : hit) {
                if (alive(effect)) effect.getRuntime().destroy(force);
            }
        }

        private static boolean alive(FXEffect effect) {
            var runtime = effect.getRuntime();
            return runtime != null && runtime.isAlive();
        }

        private static boolean matches(FXEffect effect, ResourceLocation id) {
            return id == null || id.equals(effect.getFx().getFxLocation());
        }
    }
}
