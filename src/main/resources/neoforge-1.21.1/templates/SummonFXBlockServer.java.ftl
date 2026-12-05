package ${package}.photon_plugin;

import com.lowdragmc.photon.command.BlockEffectCommand;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelAccessor;

public final class SummonFXBlockServer {

    private SummonFXBlockServer() {
    }

    public static EffectBuilder create(double x, double y, double z) {
        return new EffectBuilder(BlockPos.containing(x, y, z));
    }

    public static EffectBuilder create(BlockPos pos) {
        return new EffectBuilder(PhotonFx.immutable(pos));
    }

    public static final class EffectBuilder extends PhotonFx.Summon<EffectBuilder> {
        private final BlockPos pos;
        private boolean checkState;
        private LevelAccessor level;

        private EffectBuilder(BlockPos pos) {
            this.pos = pos;
        }

        public EffectBuilder checkState(boolean checkState) {
            this.checkState = checkState;
            return this;
        }

        public EffectBuilder level(LevelAccessor level) {
            this.level = level;
            return this;
        }

        public void send() {
            var id = resolve(pos != null);
            if (id == null) return;
            var command = fill(new BlockEffectCommand(), id);
            command.setPos(pos);
            command.setCheckState(checkState);
            ServerEffectScheduler.broadcast(PhotonFx.SYNC_DELAY, level, PhotonFx.chunk(pos), command);
        }
    }
}
