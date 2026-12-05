package ${package}.photon_plugin;

import com.lowdragmc.photon.command.RemoveBlockEffectCommand;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.LevelAccessor;
import org.slf4j.Logger;

import java.lang.reflect.Field;

public final class RemoveFXBlockServer {

    private static final Logger LOGGER = LogUtils.getLogger();

    private static final Field POS = posField();

    private RemoveFXBlockServer() {
    }

    private static Field posField() {
        try {
            var field = RemoveBlockEffectCommand.class.getDeclaredField("pos");
            field.setAccessible(true);
            return field;
        } catch (ReflectiveOperationException | RuntimeException e) {
            LOGGER.error("RemoveBlockEffectCommand.pos is not accessible: removing block FX from the server is disabled", e);
            return null;
        }
    }

    private static RemoveBlockEffectCommand command(BlockPos pos, boolean force, ResourceLocation id) {
        var command = new RemoveBlockEffectCommand();
        command.setForce(force);
        command.setLocation(id);
        try {
            POS.set(command, pos);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
        return command;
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
            if (pos == null || POS == null || invalidName()) return;
            ServerEffectScheduler.broadcast(PhotonFx.SYNC_DELAY + delay, level, PhotonFx.chunk(pos), command(pos, force, id()));
        }
    }
}
