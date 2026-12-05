package ${package}.photon_plugin;

import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = "${modid}", value = Dist.CLIENT)
public final class ClientEffectScheduler {

    private static final PhotonFx.Scheduler SCHEDULER = new PhotonFx.Scheduler();

    private ClientEffectScheduler() {
    }

    public static void queueClientWork(int delayTicks, Runnable action) {
        SCHEDULER.schedule(delayTicks, action);
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (!Minecraft.getInstance().isPaused()) SCHEDULER.tick();
        PhotonFx.guarded("effect snapshot", PhotonFx.Client::refresh);
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        SCHEDULER.clear();
        PhotonFx.Client.reset();
    }
}
