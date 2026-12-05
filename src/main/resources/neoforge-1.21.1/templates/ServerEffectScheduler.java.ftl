package ${package}.photon_plugin;

import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelAccessor;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid = "${modid}")
public final class ServerEffectScheduler {

    private static final PhotonFx.Scheduler SCHEDULER = new PhotonFx.Scheduler();

    private ServerEffectScheduler() {
    }

    public static void queueServerWork(int delayTicks, Runnable action) {
        SCHEDULER.schedule(delayTicks, action);
    }

    public static void broadcast(int delayTicks, CustomPacketPayload payload) {
        queueServerWork(delayTicks, () -> PacketDistributor.sendToAllPlayers(payload));
    }

    public static void broadcast(int delayTicks, LevelAccessor level, ChunkPos chunk, CustomPacketPayload payload) {
        if (PhotonFx.serverLevel(level) instanceof ServerLevel serverLevel) {
            queueServerWork(delayTicks, () -> PacketDistributor.sendToPlayersTrackingChunk(serverLevel, chunk, payload));
        } else {
            broadcast(delayTicks, payload);
        }
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        SCHEDULER.tick();
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        SCHEDULER.clear();
    }
}
