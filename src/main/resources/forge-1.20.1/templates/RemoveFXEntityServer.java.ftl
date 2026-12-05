package ${package}.photon_plugin;

import com.lowdragmc.photon.command.RemoveEntityEffectCommand;
import net.minecraft.world.entity.Entity;

import java.util.List;

public final class RemoveFXEntityServer {

    private RemoveFXEntityServer() {
    }

    public static RemoveBuilder destroy(Entity entity) {
        return new RemoveBuilder(PhotonFx.listOf(entity));
    }

    public static RemoveBuilder destroy(List<Entity> entities) {
        return new RemoveBuilder(PhotonFx.nonNull(entities));
    }

    public static final class RemoveBuilder extends PhotonFx.Removal<RemoveBuilder> {
        private final List<Entity> entities;

        private RemoveBuilder(List<Entity> entities) {
            this.entities = entities;
        }

        public void send() {
            if (entities.isEmpty() || invalidName()) return;
            var id = id();
            for (var entity : entities) {
                var command = new RemoveEntityEffectCommand();
                command.setEntities(List.of(entity));
                command.setForce(force);
                command.setLocation(id);
                ServerEffectScheduler.broadcast(PhotonFx.SYNC_DELAY + delay, command);
            }
        }
    }
}
