package ${package}.photon_plugin;

import com.lowdragmc.photon.client.fx.EntityEffectExecutor;
import net.minecraft.world.entity.Entity;
import net.neoforged.fml.loading.FMLEnvironment;

import java.util.List;

public final class RemoveFXEntityClient {

    private RemoveFXEntityClient() {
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
            if (entities.isEmpty() || !FMLEnvironment.getDist().isClient() || invalidName()) return;
            var id = id();
            onClient(() -> PhotonFx.Client.resolve(entities, entity -> PhotonFx.Client.destroy(EntityEffectExecutor.CACHE, entity, id, force)));
        }
    }
}
