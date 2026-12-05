package ${package}.photon_plugin;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.Arrays;
import java.util.List;
import java.util.function.Supplier;

public record ModifyBlockEffectPacket(List<BlockPos> positions, PhotonFx.Patch patch) implements PhotonPluginNetworking.PluginPacket {

    public void encode(FriendlyByteBuf buf) {
        buf.writeLongArray(positions.stream().mapToLong(BlockPos::asLong).toArray());
        patch.write(buf);
    }

    public static ModifyBlockEffectPacket decode(FriendlyByteBuf buf) {
        return new ModifyBlockEffectPacket(Arrays.stream(buf.readLongArray()).mapToObj(BlockPos::of).toList(), PhotonFx.Patch.read(buf));
    }

    public static void handle(ModifyBlockEffectPacket packet, Supplier<NetworkEvent.Context> contextSupplier) {
        var context = contextSupplier.get();
        context.enqueueWork(() -> ModifyFXBlockClient.apply(packet.positions, packet.patch));
        context.setPacketHandled(true);
    }
}
