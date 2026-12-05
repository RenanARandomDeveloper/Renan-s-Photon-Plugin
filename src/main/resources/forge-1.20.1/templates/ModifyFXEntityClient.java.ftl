package ${package}.photon_plugin;

import com.lowdragmc.photon.client.fx.EntityEffect;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.fml.loading.FMLEnvironment;
import org.joml.Quaternionf;

import java.util.List;

public final class ModifyFXEntityClient {

    private ModifyFXEntityClient() {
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

        public int send() {
            if (!FMLEnvironment.dist.isClient()) return 0;
            var patch = patch(!entities.isEmpty());
            if (patch == null) return 0;
            if (PhotonFx.Client.onThread()) return apply(entities, patch);
            PhotonFx.Client.run(() -> apply(entities, patch));
            return 0;
        }
    }

    static int apply(List<Entity> entities, PhotonFx.Patch patch) {
        var modified = new int[1];
        PhotonFx.Client.resolve(entities, entity -> modified[0] += PhotonFx.Client.modify(EntityEffect.CACHE, List.of(entity), patch, (key, effect) -> {
            var root = effect.getRuntime().getRoot();
            var offset = patch.offset();
            var rotation = patch.rotation();
            var scale = patch.scale();
            if (offset != null) {
                effect.setOffset(offset.toVector3f());
            }
            if (rotation != null) {
                var quaternion = PhotonFx.Client.quat(rotation);
                effect.setRotation(quaternion);
                if (effect.autoRotate == EntityEffect.AutoRotate.NONE) {
                    root.updateRotation(new Quaternionf(quaternion));
                }
            }
            if (scale != null) {
                effect.setScale(scale.toVector3f());
                root.updateScale(scale.toVector3f());
            }
        }));
        return modified[0];
    }
}
