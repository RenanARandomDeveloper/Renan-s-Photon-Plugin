package ${package}.photon_plugin;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.List;

public record ModifyBlockEffectPacket(List<BlockPos> positions, PhotonFx.Patch patch) implements CustomPacketPayload {

    public static final Type<ModifyBlockEffectPacket> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath("${modid}", "modify_block_effect"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ModifyBlockEffectPacket> CODEC =
            StreamCodec.ofMember(ModifyBlockEffectPacket::write, ModifyBlockEffectPacket::read);

    @Override
    public Type<ModifyBlockEffectPacket> type() {
        return TYPE;
    }

    private void write(RegistryFriendlyByteBuf buf) {
        buf.writeVarInt(positions.size());
        positions.forEach(buf::writeBlockPos);
        patch.write(buf);
    }

    private static ModifyBlockEffectPacket read(RegistryFriendlyByteBuf buf) {
        var positions = new ArrayList<BlockPos>();
        for (int remaining = PhotonFx.count(buf, 8); remaining > 0; remaining--) positions.add(buf.readBlockPos());
        return new ModifyBlockEffectPacket(positions, PhotonFx.Patch.read(buf));
    }

    public static void handle(ModifyBlockEffectPacket packet, IPayloadContext context) {
        ModifyFXBlockClient.apply(packet.positions, packet.patch);
    }
}
