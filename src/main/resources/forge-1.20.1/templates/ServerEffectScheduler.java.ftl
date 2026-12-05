package ${package}.photon_plugin;

import com.lowdragmc.lowdraglib.networking.IPacket;
import com.lowdragmc.photon.PhotonNetworking;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.function.Consumer;

@Mod.EventBusSubscriber(modid = "${modid}")
public final class ServerEffectScheduler {

    private static final PhotonFx.Scheduler SCHEDULER = new PhotonFx.Scheduler();

    private ServerEffectScheduler() {
    }

    public static void queueServerWork(int delayTicks, Runnable action) {
        SCHEDULER.schedule(delayTicks, action);
    }

    public static void broadcast(int delayTicks, IPacket packet) {
        queueServerWork(delayTicks, () -> PhotonNetworking.NETWORK.sendToAll(packet));
    }

    public static void broadcast(int delayTicks, LevelAccessor level, ChunkPos chunk, IPacket packet) {
        tracking(delayTicks, level, chunk, () -> PhotonNetworking.NETWORK.sendToAll(packet),
                loaded -> PhotonNetworking.NETWORK.sendToTrackingChunk(packet, loaded));
    }

    public static void broadcast(int delayTicks, PhotonPluginNetworking.PluginPacket packet) {
        queueServerWork(delayTicks, () -> PhotonPluginNetworking.CHANNEL.send(PacketDistributor.ALL.noArg(), packet));
    }

    public static void broadcast(int delayTicks, LevelAccessor level, ChunkPos chunk, PhotonPluginNetworking.PluginPacket packet) {
        tracking(delayTicks, level, chunk, () -> PhotonPluginNetworking.CHANNEL.send(PacketDistributor.ALL.noArg(), packet),
                loaded -> PhotonPluginNetworking.CHANNEL.send(PacketDistributor.TRACKING_CHUNK.with(() -> loaded), packet));
    }

    private static void tracking(int delayTicks, LevelAccessor level, ChunkPos chunk, Runnable toAll, Consumer<LevelChunk> toTracking) {
        var serverLevel = PhotonFx.serverLevel(level);
        queueServerWork(delayTicks, serverLevel == null ? toAll : () -> {
            var loaded = serverLevel.getChunkSource().getChunkNow(chunk.x, chunk.z);
            if (loaded != null) toTracking.accept(loaded);
        });
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END) SCHEDULER.tick();
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        SCHEDULER.clear();
    }
}
