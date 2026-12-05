package ${package}.photon_plugin;

import net.minecraft.world.entity.Entity;
import net.minecraftforge.fml.loading.FMLEnvironment;

public final class CheckFXEntity {

    private CheckFXEntity() {
    }

    public static QueryBuilder check(Entity entity) {
        return new QueryBuilder(entity);
    }

    public static final class QueryBuilder extends PhotonFx.Named<QueryBuilder> {
        private final Entity entity;

        private QueryBuilder(Entity entity) {
            this.entity = entity;
        }

        public boolean send() {
            return entity != null && FMLEnvironment.dist.isClient() && !invalidName()
                    && PhotonFx.Client.has(entity, id());
        }
    }
}
