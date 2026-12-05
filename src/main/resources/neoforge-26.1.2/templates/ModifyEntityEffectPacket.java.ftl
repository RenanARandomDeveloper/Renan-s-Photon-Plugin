package ${package}.photon_plugin;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.Arrays;
import java.util.Objects;

public record ModifyEntityEffectPacket(int[] ids, PhotonFx.Patch patch) implements CustomPacketPayload {

    public static final Type<ModifyEntityEffectPacket> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath("${modid}", "modify_entity_effect"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ModifyEntityEffectPacket> CODEC =
            StreamCodec.ofMember(ModifyEntityEffectPacket::write, ModifyEntityEffectPacket::read);

    @Override
    public Type<ModifyEntityEffectPacket> type() {
        return TYPE;
    }

    private void write(RegistryFriendlyByteBuf buf) {
        buf.writeVarInt(ids.length);
        for (int id : ids) buf.writeVarInt(id);
        patch.write(buf);
    }

    private static ModifyEntityEffectPacket read(RegistryFriendlyByteBuf buf) {
        var ids = new int[PhotonFx.count(buf, 1)];
        for (int i = 0; i < ids.length; i++) ids[i] = buf.readVarInt();
        return new ModifyEntityEffectPacket(ids, PhotonFx.Patch.read(buf));
    }

    public static void handle(ModifyEntityEffectPacket packet, IPayloadContext context) {
        var level = context.player().level();
        ModifyFXEntityClient.apply(Arrays.stream(packet.ids).mapToObj(level::getEntity).filter(Objects::nonNull).toList(), packet.patch);
    }
}
