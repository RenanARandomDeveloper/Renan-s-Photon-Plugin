package ${package}.photon_plugin;

import com.lowdragmc.photon.client.fx.FXHelper;
import com.mojang.logging.LogUtils;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.Mod;
import org.slf4j.Logger;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@Mod(value = "${modid}", dist = Dist.CLIENT)
public final class PhotonFxPreload {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final List<String> EFFECTS = List.of();

    public PhotonFxPreload() {
        Set<ResourceLocation> ids = new LinkedHashSet<>();
        for (String raw : EFFECTS) {
            ResourceLocation id = ResourceLocation.tryParse(raw);
            if (id == null) {
                LOGGER.warn("Invalid Photon effect id '{}', skipped", raw);
                continue;
            }
            ids.add(id);
        }

        if (ids.isEmpty()) {
            if (!EFFECTS.isEmpty()) {
                LOGGER.warn("None of the {} configured Photon effect(s) is valid, nothing to preload", EFFECTS.size());
            }
            return;
        }

        FXHelper.keepPreloaded(ids);
        LOGGER.info("Photon preload registered for {} effect(s): {}", ids.size(), ids);
    }
}
