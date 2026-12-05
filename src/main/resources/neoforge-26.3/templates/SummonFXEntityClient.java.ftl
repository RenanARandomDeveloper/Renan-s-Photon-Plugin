package ${package}.photon_plugin;

import com.lowdragmc.photon.client.fx.EntityEffectExecutor;
import net.minecraft.world.entity.Entity;
import net.neoforged.fml.loading.FMLEnvironment;

import java.util.List;

public final class SummonFXEntityClient {

    private SummonFXEntityClient() {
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
            if (!FMLEnvironment.getDist().isClient()) return;
            var id = resolve(!entities.isEmpty());
            if (id == null) return;
            PhotonFx.Client.run(() -> {
                var level = PhotonFx.Client.level();
                if (level == null) {
                    PhotonFx.warnOnce("Cannot summon FX '{}': client level unavailable", id);
                    return;
                }
                var fx = PhotonFx.Client.fx(id);
                if (fx == null) return;
                PhotonFx.Client.resolve(entities, entity ->
                        PhotonFx.Client.configure(new EntityEffectExecutor(fx, level, entity, autoRotate.photon), this).start());
            });
        }
    }
}
