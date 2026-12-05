package ${package}.photon_plugin;

import com.lowdragmc.photon.client.fx.BlockEffectExecutor;
import net.minecraft.core.BlockPos;
import net.neoforged.fml.loading.FMLEnvironment;

public final class RemoveFXBlockClient {

    private RemoveFXBlockClient() {
    }

    public static RemoveBuilder destroy(double x, double y, double z) {
        return new RemoveBuilder(BlockPos.containing(x, y, z));
    }

    public static RemoveBuilder destroy(BlockPos pos) {
        return new RemoveBuilder(PhotonFx.immutable(pos));
    }

    public static final class RemoveBuilder extends PhotonFx.Removal<RemoveBuilder> {
        private final BlockPos pos;

        private RemoveBuilder(BlockPos pos) {
            this.pos = pos;
        }

        public void send() {
            if (pos == null || !FMLEnvironment.getDist().isClient() || invalidName()) return;
            var id = id();
            onClient(() -> PhotonFx.Client.destroy(BlockEffectExecutor.CACHE, pos, id, force));
        }
    }
}
