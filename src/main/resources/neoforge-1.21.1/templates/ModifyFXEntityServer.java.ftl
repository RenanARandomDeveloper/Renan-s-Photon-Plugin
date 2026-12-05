package ${package}.photon_plugin;

import net.minecraft.world.entity.Entity;

import java.util.List;

public final class ModifyFXEntityServer {

    private ModifyFXEntityServer() {
    }

    public static ModifyBuilder modify(Entity entity) {
        return new ModifyBuilder(PhotonFx.listOf(entity));
    }

    public static ModifyBuilder modify(List<Entity> entities) {
        return new ModifyBuilder(PhotonFx.nonNull(entities));
    }

    public static final class ModifyBuilder extends PhotonFx.Transform<ModifyBuilder> {
        private final List<Entity> entities;

        private ModifyBuilder(List<Entity> entities) {
            this.entities = entities;
        }

        public void send() {
            var patch = patch(!entities.isEmpty());
            if (patch == null) return;
            ServerEffectScheduler.broadcast(PhotonFx.SYNC_DELAY, new ModifyEntityEffectPacket(entities.stream().mapToInt(Entity::getId).toArray(), patch));
        }
    }
}
