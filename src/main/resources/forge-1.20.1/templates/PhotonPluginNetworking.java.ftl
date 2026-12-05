package ${package}.photon_plugin;

import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.Optional;

@Mod.EventBusSubscriber(modid = "${modid}", bus = Mod.EventBusSubscriber.Bus.MOD)
public final class PhotonPluginNetworking {

    private static final String PROTOCOL_VERSION = "1";

    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation("${modid}", "photon_plugin_networking"),
            () -> PROTOCOL_VERSION,
            PROTOCOL_VERSION::equals,
            PROTOCOL_VERSION::equals
    );

    public interface PluginPacket {
    }

    private PhotonPluginNetworking() {
    }

    @SubscribeEvent
    public static void onCommonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            var toClient = Optional.of(NetworkDirection.PLAY_TO_CLIENT);
            CHANNEL.registerMessage(0, ModifyEntityEffectPacket.class,
                    ModifyEntityEffectPacket::encode, ModifyEntityEffectPacket::decode, ModifyEntityEffectPacket::handle, toClient);
            CHANNEL.registerMessage(1, ModifyBlockEffectPacket.class,
                    ModifyBlockEffectPacket::encode, ModifyBlockEffectPacket::decode, ModifyBlockEffectPacket::handle, toClient);
        });
    }
}
