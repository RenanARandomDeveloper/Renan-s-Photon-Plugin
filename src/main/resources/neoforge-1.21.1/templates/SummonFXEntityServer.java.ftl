package ${package}.photon_plugin;

import com.lowdragmc.photon.client.fx.EntityEffectExecutor;
import com.lowdragmc.photon.command.EntityEffectCommand;
import net.minecraft.world.entity.Entity;

import java.util.List;

public final class SummonFXEntityServer {

    private SummonFXEntityServer() {
    }

    public static EffectBuilder create(Entity entity) {
        return new EffectBuilder(PhotonFx.listOf(entity));
    }

    public static EffectBuilder create(List<Entity> entities) {
        return new EffectBuilder(PhotonFx.nonNull(entities));
    }

    public enum AutoRotate {
        NONE(EntityEffectExecutor.AutoRotate.NONE),
        FORWARD(EntityEffectExecutor.AutoRotate.FORWARD),
        LOOK(EntityEffectExecutor.AutoRotate.LOOK),
        XROT(EntityEffectExecutor.AutoRotate.XROT);

        private final EntityEffectExecutor.AutoRotate photon;

        AutoRotate(EntityEffectExecutor.AutoRotate photon) {
            this.photon = photon;
        }
    }

    public static final class EffectBuilder extends PhotonFx.Summon<EffectBuilder> {
        private final List<Entity> entities;
        private AutoRotate autoRotate = AutoRotate.NONE;

        private EffectBuilder(List<Entity> entities) {
            this.entities = entities;
        }

        public EffectBuilder autoRotate(AutoRotate autoRotate) {
            this.autoRotate = autoRotate == null ? AutoRotate.NONE : autoRotate;
            return this;
        }

        public void send() {
            var id = resolve(!entities.isEmpty());
            if (id == null) return;
            var command = fill(new EntityEffectCommand(), id);
            command.setEntities(entities);
            command.setAutoRotate(autoRotate.photon);
            ServerEffectScheduler.broadcast(PhotonFx.SYNC_DELAY, command);
        }
    }
}
