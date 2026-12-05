package net.renan.photonplugin.viewer.forge.particle;

import net.renan.photonplugin.viewer.common.math.Quat;
import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.forge.config.ForgeConfig;
import net.renan.photonplugin.viewer.forge.config.ForgeConfig.SubEmitterEntry;
import net.renan.photonplugin.viewer.forge.config.ForgeConfig.SubEvent;
import net.renan.photonplugin.viewer.forge.object.FEmitter;
import net.renan.photonplugin.viewer.forge.object.FObject;
import net.renan.photonplugin.viewer.forge.object.FParticleEmitter;
import net.renan.photonplugin.viewer.forge.sim.FRuntime;

import java.util.Random;

final class FTileSubEmitters {
    private FTileSubEmitters() {
    }

    static void trigger(FTile tile, SubEvent event) {
        ForgeConfig.ParticleCfg config = tile.config;
        for (SubEmitterEntry entry : config.subEmitters.emitters) {
            if (entry.event == event) {
                spawn(tile, entry);
            }
        }
    }

    private static void spawn(FTile tile, SubEmitterEntry entry) {
        FParticleEmitter emitter = tile.emitter;
        Random random = tile.random;
        int interval = Math.max(1, entry.tickInterval);
        if (tile.age % interval != 0) {
            return;
        }
        float roll = random.nextFloat();
        float probability = (float) entry.emitProbability.get(tile.getT(0), () -> tile.getMemRandom("sub_emitter_probability"));
        if (!(roll < probability)) {
            return;
        }
        FRuntime sub = emitter.sim.createSubRuntime(entry.emitter, emitter.runtime.depth + 1);
        if (sub == null) {
            return;
        }
        sub.root.transform.setPosition(tile.getWorldPos(0));
        for (FObject object : sub.objects()) {
            if (object instanceof FEmitter child) {
                if (entry.inheritColor) {
                    float[] c = tile.getRealColor(0);
                    child.rCol = c[0];
                    child.gCol = c[1];
                    child.bCol = c[2];
                    child.alpha = c[3];
                }
                if (entry.inheritSize) {
                    child.transform.setScale(tile.getRealSize(0));
                }
                if (entry.inheritRotation) {
                    Vec3 xyz = tile.getRealRotation(0);
                    child.transform.setRotation(Quat.rotationXYZ(xyz.x, xyz.y, xyz.z));
                }
            }
        }
        sub.emmit();
    }
}
