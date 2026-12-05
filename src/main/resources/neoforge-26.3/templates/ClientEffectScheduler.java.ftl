package ${package}.photon_plugin;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPauseChangeEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;

@EventBusSubscriber(modid = "${modid}", value = Dist.CLIENT)
public final class ClientEffectScheduler {

    private static final PhotonFx.Scheduler SCHEDULER = new PhotonFx.Scheduler();
    private static boolean paused;

    private ClientEffectScheduler() {
    }

    public static void queueClientWork(int delayTicks, Runnable action) {
        SCHEDULER.schedule(delayTicks, action);
    }

    @SubscribeEvent
    public static void onPauseChange(ClientPauseChangeEvent.Post event) {
        paused = event.isPaused();
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (!paused) SCHEDULER.tick();
        PhotonFx.guarded("effect snapshot", PhotonFx.Client::refresh);
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        paused = false;
        SCHEDULER.clear();
        PhotonFx.Client.reset();
    }
}
