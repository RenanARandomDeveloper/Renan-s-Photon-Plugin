package ${package}.photon_plugin;

import com.lowdragmc.photon.client.fx.BlockEffect;
import net.minecraft.core.BlockPos;
import net.minecraftforge.fml.loading.FMLEnvironment;

public final class SummonFXBlockClient {

    private SummonFXBlockClient() {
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

        private EffectBuilder(BlockPos pos) {
            this.pos = pos;
        }

        public EffectBuilder checkState(boolean checkState) {
            this.checkState = checkState;
            return this;
        }

        public void send() {
            if (!FMLEnvironment.dist.isClient()) return;
            var id = resolve(pos != null);
            if (id == null) return;
            PhotonFx.Client.run(() -> {
                var level = PhotonFx.Client.level();
                if (level == null || !level.isLoaded(pos)) {
                    PhotonFx.warnOnce("Cannot summon FX '{}': chunk not loaded", id);
                    return;
                }
                var fx = PhotonFx.Client.fx(id);
                if (fx == null) return;
                PhotonFx.Client.prune(BlockEffect.CACHE, pos);
                var effect = PhotonFx.Client.configure(new BlockEffect(fx, level, pos), this);
                effect.setCheckState(checkState);
                effect.start();
            });
        }
    }
}
