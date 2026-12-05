package ${package}.photon_plugin;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.Arrays;
import java.util.List;

public record ModifyBlockEffectPacket(List<BlockPos> positions, PhotonFx.Patch patch) implements CustomPacketPayload {

    public static final Type<ModifyBlockEffectPacket> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath("${modid}", "modify_block_effect"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ModifyBlockEffectPacket> CODEC =
            StreamCodec.ofMember(ModifyBlockEffectPacket::write, ModifyBlockEffectPacket::read);

    @Override
    public Type<ModifyBlockEffectPacket> type() {
        return TYPE;
    }

    private void write(RegistryFriendlyByteBuf buf) {
        buf.writeLongArray(positions.stream().mapToLong(BlockPos::asLong).toArray());
        patch.write(buf);
    }

    private static ModifyBlockEffectPacket read(RegistryFriendlyByteBuf buf) {
        return new ModifyBlockEffectPacket(Arrays.stream(buf.readLongArray()).mapToObj(BlockPos::of).toList(), PhotonFx.Patch.read(buf));
    }

    public static void handle(ModifyBlockEffectPacket packet, IPayloadContext context) {
        ModifyFXBlockClient.apply(packet.positions, packet.patch);
    }
}
