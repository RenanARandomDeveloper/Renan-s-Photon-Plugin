package ${package}.photon_plugin;

import com.lowdragmc.photon.client.fx.BlockEffectExecutor;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.loading.FMLEnvironment;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.List;

public final class ModifyFXBlockClient {

    private ModifyFXBlockClient() {
    }

    public static ModifyBuilder modify(BlockPos pos) {
        return new ModifyBuilder(PhotonFx.listOf(PhotonFx.immutable(pos)));
    }

    public static ModifyBuilder modify(double x, double y, double z) {
        return new ModifyBuilder(List.of(BlockPos.containing(x, y, z)));
    }

    public static ModifyBuilder modify(List<BlockPos> positions) {
        return new ModifyBuilder(PhotonFx.immutableAll(positions));
    }

    public static final class ModifyBuilder extends PhotonFx.Transform<ModifyBuilder> {
        private final List<BlockPos> positions;

        private ModifyBuilder(List<BlockPos> positions) {
            this.positions = positions;
        }

        public int send() {
            if (!FMLEnvironment.getDist().isClient()) return 0;
            var patch = patch(!positions.isEmpty());
            if (patch == null) return 0;
            if (PhotonFx.Client.onThread()) return apply(positions, patch);
            PhotonFx.Client.run(() -> apply(positions, patch));
            return 0;
        }
    }

    static int apply(List<BlockPos> positions, PhotonFx.Patch patch) {
        return PhotonFx.Client.modify(BlockEffectExecutor.CACHE, positions, patch, (pos, effect) -> {
            var root = effect.getRuntime().getRoot();
            if (patch.offset() instanceof Vec3 offset) {
                effect.setOffset(offset.toVector3f());
                root.updatePos(new Vector3f(pos.getX() + 0.5f, pos.getY() + 0.5f, pos.getZ() + 0.5f).add(offset.toVector3f()));
            }
            if (patch.rotation() instanceof Vec3 rotation) {
                var quaternion = PhotonFx.Client.quat(rotation);
                effect.setRotation(quaternion);
                root.updateRotation(new Quaternionf(quaternion));
            }
            if (patch.scale() instanceof Vec3 scale) {
                effect.setScale(scale.toVector3f());
                root.updateScale(scale.toVector3f());
            }
        });
    }
}
