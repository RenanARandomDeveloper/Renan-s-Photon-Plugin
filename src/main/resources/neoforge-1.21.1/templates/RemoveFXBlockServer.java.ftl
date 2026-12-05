package ${package}.photon_plugin;

import com.lowdragmc.photon.command.RemoveBlockEffectCommand;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.LevelAccessor;

public final class RemoveFXBlockServer {

    private RemoveFXBlockServer() {
    }

    public static RemoveBuilder destroy(double x, double y, double z) {
        return new RemoveBuilder(BlockPos.containing(x, y, z));
    }

    public static RemoveBuilder destroy(BlockPos pos) {
        return new RemoveBuilder(PhotonFx.immutable(pos));
    }

    public static final class RemoveBuilder extends PhotonFx.Removal<RemoveBuilder> {
        private final BlockPos pos;
        private LevelAccessor level;

        private RemoveBuilder(BlockPos pos) {
            this.pos = pos;
        }

        public RemoveBuilder level(LevelAccessor level) {
            this.level = level;
            return this;
        }

        public void send() {
            if (pos == null || invalidName()) return;
            ServerEffectScheduler.broadcast(PhotonFx.SYNC_DELAY + delay, level, PhotonFx.chunk(pos), new BlockRemovePayload(pos, force, id()));
        }
    }

    private static final class BlockRemovePayload extends RemoveBlockEffectCommand {
        private BlockRemovePayload(BlockPos pos, boolean force, ResourceLocation id) {
            this.pos = pos;
            this.force = force;
            this.location = id;
        }
    }
}
