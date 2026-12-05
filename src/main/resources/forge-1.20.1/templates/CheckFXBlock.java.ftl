package ${package}.photon_plugin;

import net.minecraft.core.BlockPos;
import net.minecraftforge.fml.loading.FMLEnvironment;

public final class CheckFXBlock {

    private CheckFXBlock() {
    }

    public static QueryBuilder check(BlockPos pos) {
        return new QueryBuilder(pos);
    }

    public static QueryBuilder check(double x, double y, double z) {
        return new QueryBuilder(BlockPos.containing(x, y, z));
    }

    public static final class QueryBuilder extends PhotonFx.Named<QueryBuilder> {
        private final BlockPos pos;

        private QueryBuilder(BlockPos pos) {
            this.pos = pos;
        }

        public boolean send() {
            return pos != null && FMLEnvironment.dist.isClient() && !invalidName()
                    && PhotonFx.Client.has(pos, id());
        }
    }
}
