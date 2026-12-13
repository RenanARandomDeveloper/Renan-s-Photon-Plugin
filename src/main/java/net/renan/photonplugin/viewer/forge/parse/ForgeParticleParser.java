package net.renan.photonplugin.viewer.forge.parse;

import net.renan.photonplugin.viewer.common.nbt.NbtTag.CompoundTag;
import net.renan.photonplugin.viewer.common.nbt.NbtTag.ListTag;
import net.renan.photonplugin.viewer.forge.config.ForgeConfig.*;
import net.renan.photonplugin.viewer.forge.expr.FNum;
import net.renan.photonplugin.viewer.forge.expr.FNum.FNum3;

final class ForgeParticleParser {
    private ForgeParticleParser() {
    }

    static ParticleCfg readParticle(CompoundTag c, ForgeScene scene) {
        ParticleCfg p = new ParticleCfg();
        p.material.material = ForgeRenderParser.textureMaterial("textures/particle/glow.png", 0.01f, scene);
        p.duration = ForgeNbt.integer(c, "duration", p.duration);
        p.looping = ForgeNbt.bool(c, "looping", p.looping);
        p.startDelay = ForgeFields.fn(c, "startDelay", p.startDelay);
        p.startLifetime = ForgeFields.fn(c, "startLifetime", p.startLifetime);
        p.startSpeed = ForgeFields.fn(c, "startSpeed", p.startSpeed);
        p.startSize = ForgeFields.fn3(c, "startSize", p.startSize);
        p.startRotation = ForgeFields.fn3(c, "startRotation", p.startRotation);
        p.startColor = ForgeFields.fn(c, "startColor", p.startColor);
        p.simulationSpace = ForgeNbt.enumValue(c, "simulationSpace", Space.class, p.simulationSpace);
        p.maxParticles = ForgeNbt.integer(c, "maxParticles", p.maxParticles);

        // A config saved before simulationSpace existed: startSize is one number for all three axes, startRotation is
        // read with x and z swapped, and the space is World.
        if (!c.has("simulationSpace")) {
            FNum size = FNum.parse(c.get("startSize"), 0.1);
            p.startSize = new FNum3(size, size, size);
            p.startRotation = new FNum3(p.startRotation.z(), p.startRotation.y(), p.startRotation.x());
            p.simulationSpace = Space.World;
        }

        readEmission(c.getCompound("emission"), p.emission);
        ForgeShapeParser.readShape(c.getCompound("shape"), p.shape, scene);
        ForgeRenderParser.readMaterialSetting(c.getCompound("material"), p.material, scene);
        ForgeRenderParser.readRenderer(c.getCompound("renderer"), p.renderer);
        if (p.renderer.renderMode == RenderMode.Model) {
            String note = "Model render mode: the viewer draws a unit cube with the particle's texture; the model '"
                    + p.renderer.modelLocation + "'" + (p.renderer.useBlockUV ? " and its block-atlas UVs (useBlockUV)" : "")
                    + " need the game's resources and are not reproduced";
            if (!scene.notes.contains(note)) {
                scene.notes.add(note);
            }
        }
        readPhysics(c.getCompound("physics"), p.physics);
        ForgeRenderParser.readLight(c.getCompound("lights"), p.lights);

        CompoundTag vol = c.getCompound("velocityOverLifetime");
        ForgeFields.toggle(vol, p.velocityOverLifetime);
        p.velocityOverLifetime.linear = ForgeFields.fn3(vol, "linear", p.velocityOverLifetime.linear);
        p.velocityOverLifetime.orbitalMode = ForgeNbt.enumValue(vol, "orbitalMode", OrbitalMode.class, p.velocityOverLifetime.orbitalMode);
        p.velocityOverLifetime.orbital = ForgeFields.fn3(vol, "orbital", p.velocityOverLifetime.orbital);
        p.velocityOverLifetime.offset = ForgeFields.fn3(vol, "offset", p.velocityOverLifetime.offset);
        p.velocityOverLifetime.speedModifier = ForgeFields.fn(vol, "speedModifier", p.velocityOverLifetime.speedModifier);

        CompoundTag inherit = c.getCompound("inheritVelocity");
        ForgeFields.toggle(inherit, p.inheritVelocity);
        p.inheritVelocity.mode = ForgeNbt.enumValue(inherit, "mode", InheritMode.class, p.inheritVelocity.mode);
        p.inheritVelocity.multiply = ForgeFields.fn(inherit, "multiply", p.inheritVelocity.multiply);

        CompoundTag lbes = c.getCompound("lifetimeByEmitterSpeed");
        ForgeFields.toggle(lbes, p.lifetimeByEmitterSpeed);
        p.lifetimeByEmitterSpeed.multiplier = ForgeFields.fn(lbes, "multiplier", p.lifetimeByEmitterSpeed.multiplier);
        ForgeFields.range(lbes, "speedRange", p.lifetimeByEmitterSpeed.speedRange);

        CompoundTag force = c.getCompound("forceOverLifetime");
        ForgeFields.toggle(force, p.forceOverLifetime);
        p.forceOverLifetime.force = ForgeFields.fn3(force, "force", p.forceOverLifetime.force);
        p.forceOverLifetime.simulationSpace = ForgeNbt.enumValue(force, "simulationSpace", Space.class, p.forceOverLifetime.simulationSpace);

        CompoundTag col = c.getCompound("colorOverLifetime");
        ForgeFields.toggle(col, p.colorOverLifetime);
        p.colorOverLifetime.color = ForgeFields.fn(col, "color", p.colorOverLifetime.color);

        CompoundTag cbs = c.getCompound("colorBySpeed");
        ForgeFields.toggle(cbs, p.colorBySpeed);
        p.colorBySpeed.color = ForgeFields.fn(cbs, "color", p.colorBySpeed.color);
        ForgeFields.range(cbs, "speedRange", p.colorBySpeed.speedRange);

        CompoundTag sol = c.getCompound("sizeOverLifetime");
        ForgeFields.toggle(sol, p.sizeOverLifetime);
        p.sizeOverLifetime.size = ForgeFields.fn3(sol, "size", p.sizeOverLifetime.size);
        // Older files save one "scale" for all three axes.
        if (sol.has("scale")) {
            FNum scale = FNum.parse(sol.get("scale"), 1);
            p.sizeOverLifetime.size = new FNum3(scale, scale, scale);
        }

        CompoundTag sbs = c.getCompound("sizeBySpeed");
        ForgeFields.toggle(sbs, p.sizeBySpeed);
        p.sizeBySpeed.size = ForgeFields.fn3(sbs, "size", p.sizeBySpeed.size);
        ForgeFields.range(sbs, "speedRange", p.sizeBySpeed.speedRange);

        CompoundTag rol = c.getCompound("rotationOverLifetime");
        ForgeFields.toggle(rol, p.rotationOverLifetime);
        p.rotationOverLifetime.roll = ForgeFields.fn(rol, "roll", p.rotationOverLifetime.roll);
        p.rotationOverLifetime.pitch = ForgeFields.fn(rol, "pitch", p.rotationOverLifetime.pitch);
        p.rotationOverLifetime.yaw = ForgeFields.fn(rol, "yaw", p.rotationOverLifetime.yaw);

        CompoundTag rbs = c.getCompound("rotationBySpeed");
        ForgeFields.toggle(rbs, p.rotationBySpeed);
        p.rotationBySpeed.roll = ForgeFields.fn(rbs, "roll", p.rotationBySpeed.roll);
        p.rotationBySpeed.pitch = ForgeFields.fn(rbs, "pitch", p.rotationBySpeed.pitch);
        p.rotationBySpeed.yaw = ForgeFields.fn(rbs, "yaw", p.rotationBySpeed.yaw);
        ForgeFields.range(rbs, "speedRange", p.rotationBySpeed.speedRange);

        readNoise(c.getCompound("noise"), p.noise);
        ForgeRenderParser.readUvAnimation(c.getCompound("uvAnimation"), p.uvAnimation);
        ForgeBeamTrailParser.readTrails(c.getCompound("trails"), p.trails, scene);
        readSubEmitters(c.getCompound("subEmitters"), p.subEmitters);
        return p;
    }

    private static void readEmission(CompoundTag c, EmissionCfg out) {
        out.rate = ForgeFields.fn(c, "emissionRate", out.rate);
        out.mode = ForgeNbt.enumValue(c, "emissionMode", EmissionMode.class, out.mode);
        ListTag bursts = c.getList("bursts");
        for (int i = 0; i < bursts.size(); i++) {
            if (bursts.get(i) instanceof CompoundTag b) {
                Burst burst = new Burst();
                burst.time = ForgeNbt.integer(b, "time", burst.time);
                burst.count = ForgeFields.fn(b, "count", burst.count);
                burst.cycles = ForgeNbt.integer(b, "cycles", burst.cycles);
                burst.interval = ForgeNbt.integer(b, "interval", burst.interval);
                burst.probability = ForgeNbt.real(b, "probability", burst.probability);
                out.bursts.add(burst);
            }
        }
    }

    private static void readPhysics(CompoundTag c, PhysicsCfg out) {
        ForgeFields.toggle(c, out);
        out.hasCollision = ForgeNbt.bool(c, "hasCollision", out.hasCollision);
        out.removedWhenCollided = ForgeNbt.bool(c, "removedWhenCollided", out.removedWhenCollided);
        out.friction = ForgeFields.fn(c, "friction", out.friction);
        out.gravity = ForgeFields.fn(c, "gravity", out.gravity);
        out.bounceChance = ForgeFields.fn(c, "bounceChance", out.bounceChance);
        out.bounceRate = ForgeFields.fn(c, "bounceRate", out.bounceRate);
        out.bounceSpreadRate = ForgeFields.fn(c, "bounceSpreadRate", out.bounceSpreadRate);
    }

    private static void readNoise(CompoundTag c, NoiseCfg out) {
        ForgeFields.toggle(c, out);
        out.frequency = ForgeNbt.real(c, "frequency", out.frequency);
        out.quality = ForgeNbt.enumValue(c, "quality", NoiseQuality.class, out.quality);
        CompoundTag remap = c.getCompound("remap");
        out.remapEnable = ForgeNbt.bool(remap, "enable", out.remapEnable);
        out.remapCurve = ForgeFields.fn(remap, "remapCurve", out.remapCurve);
        out.position = ForgeFields.fn3(c, "position", out.position);
        out.rotation = ForgeFields.fn(c, "rotation", out.rotation);
        out.size = ForgeFields.fn(c, "size", out.size);
    }

    private static void readSubEmitters(CompoundTag c, SubEmittersCfg out) {
        ForgeFields.toggle(c, out);
        ListTag list = c.getList("emitters");
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i) instanceof CompoundTag e) {
                SubEmitterEntry entry = new SubEmitterEntry();
                entry.emitter = ForgeNbt.string(e, "emitter", "");
                entry.event = ForgeNbt.enumValue(e, "event", SubEvent.class, entry.event);
                entry.emitProbability = ForgeFields.fn(e, "emitProbability", entry.emitProbability);
                entry.tickInterval = Math.max(1, ForgeNbt.integer(e, "tickInterval", entry.tickInterval));
                entry.inheritColor = ForgeNbt.bool(e, "inheritColor", false);
                entry.inheritSize = ForgeNbt.bool(e, "inheritSize", false);
                entry.inheritRotation = ForgeNbt.bool(e, "inheritRotation", false);
                entry.inheritLifetime = ForgeNbt.bool(e, "inheritLifetime", false);
                entry.inheritDuration = ForgeNbt.bool(e, "inheritDuration", false);
                out.emitters.add(entry);
            }
        }
    }
}
