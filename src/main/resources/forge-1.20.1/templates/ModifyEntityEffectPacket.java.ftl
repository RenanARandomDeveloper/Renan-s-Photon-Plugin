package ${package}.photon_plugin;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.Arrays;
import java.util.Objects;
import java.util.function.Supplier;

public record ModifyEntityEffectPacket(int[] ids, PhotonFx.Patch patch) implements PhotonPluginNetworking.PluginPacket {

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarIntArray(ids);
        patch.write(buf);
    }

    public static ModifyEntityEffectPacket decode(FriendlyByteBuf buf) {
        return new ModifyEntityEffectPacket(buf.readVarIntArray(), PhotonFx.Patch.read(buf));
    }

    public static void handle(ModifyEntityEffectPacket packet, Supplier<NetworkEvent.Context> contextSupplier) {
        var context = contextSupplier.get();
        context.enqueueWork(() -> {
            var level = PhotonFx.Client.level();
            if (level == null) return;
            ModifyFXEntityClient.apply(Arrays.stream(packet.ids).mapToObj(level::getEntity).filter(Objects::nonNull).toList(), packet.patch);
        });
        context.setPacketHandled(true);
    }
}
