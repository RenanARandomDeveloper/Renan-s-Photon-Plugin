package ${package}.photon_plugin;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelAccessor;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.stream.Collectors;

public final class ModifyFXBlockServer {

    private ModifyFXBlockServer() {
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
        private LevelAccessor level;

        private ModifyBuilder(List<BlockPos> positions) {
            this.positions = positions;
        }

        public ModifyBuilder level(LevelAccessor level) {
            this.level = level;
            return this;
        }

        public void send() {
            var patch = patch(!positions.isEmpty());
            if (patch == null) return;
            if (PhotonFx.serverLevel(level) == null) {
                ServerEffectScheduler.broadcast(PhotonFx.SYNC_DELAY, new ModifyBlockEffectPacket(positions, patch));
                return;
            }
            positions.stream()
                    .collect(Collectors.groupingBy(PhotonFx::chunk, LinkedHashMap::new, Collectors.toList()))
                    .forEach((chunk, inChunk) ->
                            ServerEffectScheduler.broadcast(PhotonFx.SYNC_DELAY, level, chunk, new ModifyBlockEffectPacket(inChunk, patch)));
        }
    }
}
