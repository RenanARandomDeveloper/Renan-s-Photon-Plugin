package ${package}.photon_plugin;

import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

@EventBusSubscriber(modid = "${modid}", bus = EventBusSubscriber.Bus.MOD)
public final class PhotonPluginNetworking {

    private PhotonPluginNetworking() {
    }

    @SubscribeEvent
    public static void registerPayloads(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("${modid}");

        registrar.playToClient(ModifyEntityEffectPacket.TYPE, ModifyEntityEffectPacket.CODEC, ModifyEntityEffectPacket::handle);
        registrar.playToClient(ModifyBlockEffectPacket.TYPE, ModifyBlockEffectPacket.CODEC, ModifyBlockEffectPacket::handle);
    }
}
