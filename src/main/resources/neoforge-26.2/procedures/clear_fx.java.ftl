if (net.neoforged.fml.loading.FMLEnvironment.getDist() == net.neoforged.api.distmarker.Dist.CLIENT) {
var mc = net.minecraft.client.Minecraft.getInstance();
if (mc.player != null && mc.isSameThread()) {

if (mc.particleEngine instanceof com.lowdragmc.photon.core.mixins.accessor.ParticleEngineAccessor accessor) {
accessor.getParticles().entrySet().removeIf(entry ->
entry.getKey() == com.lowdragmc.photon.client.render.PhotonParticleRenderTypes.FX);
}
com.lowdragmc.photon.client.fx.VanillaParticleHost.onWipe();
com.lowdragmc.photon.client.fx.EntityEffectExecutor.CACHE.clear();
com.lowdragmc.photon.client.fx.BlockEffectExecutor.CACHE.clear();
}
}