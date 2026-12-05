package net.renan.photonplugin.viewer.neo.parse.object;

import net.renan.photonplugin.viewer.common.nbt.NbtTag;
import net.renan.photonplugin.viewer.neo.model.module.*;
import net.renan.photonplugin.viewer.neo.model.number.NumberFunction;
import net.renan.photonplugin.viewer.neo.model.number.Range;
import net.renan.photonplugin.viewer.neo.model.number.ValueSpace;
import net.renan.photonplugin.viewer.neo.model.object.ParticleEmitterConfig;
import net.renan.photonplugin.viewer.neo.model.setting.*;
import net.renan.photonplugin.viewer.neo.model.setting.motion.CollisionSetting;
import net.renan.photonplugin.viewer.neo.model.setting.motion.ExternalForces;
import net.renan.photonplugin.viewer.neo.model.setting.motion.Noise;
import net.renan.photonplugin.viewer.neo.model.setting.motion.Physics;
import net.renan.photonplugin.viewer.neo.parse.NbtValues;
import net.renan.photonplugin.viewer.neo.parse.NumberFunctionParser;
import net.renan.photonplugin.viewer.neo.parse.ParseUtil;

import java.util.ArrayList;
import java.util.List;

public final class ParticleEmitterParser {
    private ParticleEmitterParser() {
    }

    public static ParticleEmitterConfig parse(NbtTag.CompoundTag c) {
        ParticleEmitterConfig cfg = new ParticleEmitterConfig();
        cfg.duration = c.getInt("duration", 100);
        cfg.looping = c.getBoolean("looping", true);
        cfg.prewarm = c.getInt("prewarm", 0);
        cfg.simulationSpace = switch (c.getString("simulationSpace", "Local")) {
            case "World" -> ParticleEmitterConfig.SimulationSpace.WORLD;
            case "Custom" -> ParticleEmitterConfig.SimulationSpace.CUSTOM;
            default -> ParticleEmitterConfig.SimulationSpace.LOCAL;
        };
        cfg.customSpaceId = c.getString("customSpace", "");
        cfg.maxParticles = c.getInt("maxParticles", 2000);
        // a file with no mode, or one naming an unknown mode, plays once (as Photon reads it)
        cfg.lifetimeMode = switch (c.getString("lifetimeMode", "Once")) {
            case "Loop" -> ParticleEmitterConfig.LifetimeMode.LOOP;
            case "PingPong" -> ParticleEmitterConfig.LifetimeMode.PING_PONG;
            default -> ParticleEmitterConfig.LifetimeMode.ONCE;
        };
        cfg.startDelay = NumberFunctionParser.parse(c.get("startDelay"), 0);
        cfg.startLifetime = NumberFunctionParser.parse(c.get("startLifetime"), 100);
        cfg.startSpeed = NumberFunctionParser.parse(c.get("startSpeed"), 1);
        cfg.startSize = NumberFunctionParser.parse3(c.get("startSize"), 0.1, 0.1, 0.1);
        cfg.startRotation = NumberFunctionParser.parse3(c.get("startRotation"), 0, 0, 0);
        cfg.startColor = NumberFunctionParser.parse(c.get("startColor"), -1);

        cfg.shape = ShapeParser.parseShapeSetting(c.getCompound("shape"));
        cfg.emission = parseEmission(c.getCompound("emission"));
        cfg.renderer = RendererParser.parseParticleRenderer(c.getCompound("renderer"));

        NbtTag.CompoundTag col = c.getCompound("colorOverLifetime");
        cfg.colorOverLifetime = new ColorOverLifetime(col.getBoolean("_enable", false),
                NumberFunctionParser.parse(col.get("color"), -1));

        NbtTag.CompoundTag siz = c.getCompound("sizeOverLifetime");
        cfg.sizeOverLifetime = new SizeOverLifetime(siz.getBoolean("_enable", false),
                NumberFunctionParser.parse3(siz.get("size"), 1, 1, 1));

        NbtTag.CompoundTag rot = c.getCompound("rotationOverLifetime");
        cfg.rotationOverLifetime = new RotationOverLifetime(rot.getBoolean("_enable", false),
                NumberFunctionParser.parse(rot.get("yaw"), 0), NumberFunctionParser.parse(rot.get("pitch"), 0),
                NumberFunctionParser.parse(rot.get("roll"), 0),
                ValueSpace.parse(rot.getString("space", "Local"), ValueSpace.LOCAL), rot.getString("customSpace", ""));

        NbtTag.CompoundTag cbs = c.getCompound("colorBySpeed");
        cfg.colorBySpeed = new ColorBySpeed(cbs.getBoolean("_enable", false),
                NumberFunctionParser.parse(cbs.get("color"), -1), parseSpeedRange(cbs));

        NbtTag.CompoundTag sbs = c.getCompound("sizeBySpeed");
        cfg.sizeBySpeed = new SizeBySpeed(sbs.getBoolean("_enable", false),
                NumberFunctionParser.parse3(sbs.get("size"), 1, 1, 1), parseSpeedRange(sbs));

        NbtTag.CompoundTag rbs = c.getCompound("rotationBySpeed");
        cfg.rotationBySpeed = new RotationBySpeed(rbs.getBoolean("_enable", false),
                NumberFunctionParser.parse(rbs.get("yaw"), 0), NumberFunctionParser.parse(rbs.get("pitch"), 0),
                NumberFunctionParser.parse(rbs.get("roll"), 0), parseSpeedRange(rbs));

        NbtTag.CompoundTag vol = c.getCompound("velocityOverLifetime");
        cfg.velocityOverLifetime = new VelocityOverLifetime(vol.getBoolean("_enable", false),
                NumberFunctionParser.parse3(vol.get("linear"), 0, 0, 0),
                parseOrbitalMode(vol.getString("orbitalMode", "AngularVelocity")),
                NumberFunctionParser.parse3(vol.get("orbital"), 0, 0, 0),
                NumberFunctionParser.parse3(vol.get("offset"), 0, 0, 0),
                NumberFunctionParser.parse(vol.get("radial"), 0),
                NumberFunctionParser.parse(vol.get("speedModifier"), 1),
                ValueSpace.parse(vol.getString("space", "Local"), ValueSpace.LOCAL), vol.getString("customSpace", ""));

        NbtTag.CompoundTag lights = c.getCompound("lights");
        cfg.lights = lights.has("_enable")
                ? new LightOverLifetime(lights.getBoolean("_enable", true),
                NumberFunctionParser.parse(lights.get("skyLight"), 15),
                NumberFunctionParser.parse(lights.get("blockLight"), 15))
                : LightOverLifetime.fullBright();

        cfg.lightEmission = parseLightEmission(c.getCompound("lightEmission"));

        NbtTag.CompoundTag uv = c.getCompound("uvAnimation");
        cfg.uvAnimation = RendererParser.parseUvAnimation(uv);

        NbtTag.CompoundTag iv = c.getCompound("inheritVelocity");
        cfg.inheritVelocity = new InheritVelocity(iv.getBoolean("_enable", false),
                "INITIAL".equals(iv.getString("mode", "INITIAL")) ? InheritVelocity.Mode.INITIAL : InheritVelocity.Mode.CURRENT,
                NumberFunctionParser.parse(iv.get("multiply"), 1));

        cfg.physics = parsePhysics(c.getCompound("physics"));

        NbtTag.CompoundTag fol = c.getCompound("forceOverLifetime");
        cfg.forceOverLifetime = new ForceOverLifetime(fol.getBoolean("_enable", false),
                NumberFunctionParser.parse3(fol.get("force"), 0, 0, 0),
                ValueSpace.parse(fol.getString("simulationSpace", "Local"), ValueSpace.LOCAL),
                fol.getString("customSpace", ""));

        NbtTag.CompoundTag ext = c.getCompound("externalForces");
        cfg.externalForces = new ExternalForces(ext.getBoolean("_enable", false),
                NumberFunctionParser.parse(ext.get("multiplier"), 1),
                "List".equals(ext.getString("influenceFilter", "SceneAll")) ? ExternalForces.Filter.LIST : ExternalForces.Filter.SCENE_ALL,
                parseInfluenceIds(ext.getCompound("influenceList")));

        NbtTag.CompoundTag noise = c.getCompound("noise");
        NbtTag.CompoundTag remap = noise.getCompound("remap");
        cfg.noise = new Noise(noise.getBoolean("_enable", false), noise.getFloat("frequency", 1f),
                parseNoiseQuality(noise.getString("quality", "Noise2D")), remap.getBoolean("_enable", false),
                NumberFunctionParser.parse(remap.get("remapCurve"), 0.5), NumberFunctionParser.parse3(noise.get("position"), 0, 0, 0),
                NumberFunctionParser.parse(noise.get("rotation"), 0), NumberFunctionParser.parse(noise.get("size"), 0));

        NbtTag.CompoundTag lbes = c.getCompound("lifetimeByEmitterSpeed");
        cfg.lifetimeByEmitterSpeed = new LifetimeByEmitterSpeed(lbes.getBoolean("_enable", false),
                NumberFunctionParser.parse(lbes.get("multiplier"), 1), parseSpeedRange(lbes));

        cfg.trails = BeamTrailParser.parseTrailsOnParticle(c.getCompound("trails"));
        cfg.subEmitters = parseSubEmitters(c.getCompound("subEmitters"));
        return cfg;
    }

    private static SubEmittersSetting parseSubEmitters(NbtTag.CompoundTag s) {
        List<SubEmitterDef> defs = new ArrayList<>();

        NbtTag.ListTag emitters = ParseUtil.resolveList(s, "emitters");
        for (int i = 0; i < emitters.size(); i++) {
            if (emitters.get(i) instanceof NbtTag.CompoundTag e) {
                String fxLocation = e.getString("fxLocation", "");
                SubEmitterDef.Event event = switch (e.getString("event", "Birth")) {
                    case "Birth" -> SubEmitterDef.Event.BIRTH;
                    case "Death" -> SubEmitterDef.Event.DEATH;
                    case "Collision" -> SubEmitterDef.Event.COLLISION;
                    case "FirstCollision" -> SubEmitterDef.Event.FIRST_COLLISION;
                    case "Tick" -> SubEmitterDef.Event.TICK;
                    case "TriggerEnter" -> SubEmitterDef.Event.TRIGGER_ENTER;
                    case "TriggerExit" -> SubEmitterDef.Event.TRIGGER_EXIT;
                    default -> SubEmitterDef.Event.UNSUPPORTED;
                };
                SubEmitterDef.Surface surface = switch (e.getString("surface", "Any")) {
                    case "Blocks" -> SubEmitterDef.Surface.BLOCKS;
                    case "Fluids" -> SubEmitterDef.Surface.FLUIDS;
                    case "Entities" -> SubEmitterDef.Surface.ENTITIES;
                    case "Colliders" -> SubEmitterDef.Surface.COLLIDERS;
                    default -> SubEmitterDef.Surface.ANY;
                };
                defs.add(new SubEmitterDef(fxLocation.isEmpty() ? null : fxLocation, event,
                        NumberFunctionParser.parse(e.get("emitProbability"), 0), Math.max(1, e.getInt("tickInterval", 1)),
                        e.getBoolean("inheritColor", false), e.getBoolean("inheritSize", false),
                        e.getBoolean("inheritRotation", false), e.getBoolean("inheritLifetime", false),
                        e.getBoolean("inheritDuration", false),
                        e.getBoolean("spawnAtContact", false), e.getBoolean("alignToNormal", false), surface));
            }
        }
        return new SubEmittersSetting(s.getBoolean("_enable", false), defs);
    }

    private static Physics parsePhysics(NbtTag.CompoundTag phys) {
        return new Physics(phys.getBoolean("_enable", false), phys.getBoolean("hasCollision", true),
                phys.getBoolean("removedWhenCollided", false), NumberFunctionParser.parse(phys.get("friction"), 1),
                NumberFunctionParser.parse(phys.get("collidedFriction"), 0.7f),
                NumberFunctionParser.parse(phys.get("gravity"), 0), NumberFunctionParser.parse(phys.get("bounceChance"), 1),
                NumberFunctionParser.parse(phys.get("bounceRate"), 1),
                NumberFunctionParser.parse(phys.get("bounceSpreadRate"), 0),
                parseCollisionSetting(phys.getCompound("collision")));
    }

    private static CollisionSetting parseCollisionSetting(NbtTag.CompoundTag c) {
        NbtTag.CompoundTag response = c.getCompound("response");
        NbtTag.CompoundTag filters = c.getCompound("filters");
        NbtTag.CompoundTag events = c.getCompound("events");
        NbtTag.CompoundTag advanced = c.getCompound("advanced");
        CollisionSetting.Dedupe dedupe = switch (events.getString("dedupe", "Off")) {
            case "PerParticle" -> CollisionSetting.Dedupe.PER_PARTICLE;
            case "PerEmitter" -> CollisionSetting.Dedupe.PER_EMITTER;
            case "PerGroup" -> CollisionSetting.Dedupe.PER_GROUP;
            default -> CollisionSetting.Dedupe.OFF;
        };
        return new CollisionSetting(c.getBoolean("colliders", true),
                "Point".equals(c.getString("shape", "Box")) ? CollisionSetting.Shape.POINT : CollisionSetting.Shape.BOX,
                c.getFloat("radiusScale", 1f), c.getBoolean("killOnTriggerEnter", false),
                new CollisionSetting.Response(NumberFunctionParser.parse(response.get("dampen"), 0),
                        NumberFunctionParser.parse(response.get("lifetimeLoss"), 0), response.getFloat("minKillSpeed", 0f),
                        response.getFloat("maxKillSpeed", 0f), response.getInt("maxBounces", 0),
                        response.getInt("killAfterImpacts", 0), response.getBoolean("stick", false)),
                new CollisionSetting.Filters(
                        "List".equals(filters.getString("colliderFilter", "SceneAll"))
                                ? CollisionSetting.ColliderFilter.LIST : CollisionSetting.ColliderFilter.SCENE_ALL,
                        parseIdList(filters.get("colliderList"))),
                new CollisionSetting.Events(events.getFloat("minImpactSpeed", 0f), dedupe, events.getInt("cooldown", 0),
                        events.getString("group", "")),
                new CollisionSetting.Advanced(advanced.getInt("maxContacts", 4), advanced.getBoolean("depenetrate", true),
                        advanced.getFloat("maxDepenetration", 0.5f)));
    }

    private static List<String> parseIdList(NbtTag tag) {
        List<String> ids = new ArrayList<>();
        NbtTag.ListTag list;
        if (tag instanceof NbtTag.ListTag bare) {
            list = bare;
        } else if (tag instanceof NbtTag.CompoundTag wrapper) {
            list = wrapper.get("uid") instanceof NbtTag.ListTag uid ? uid
                    : wrapper.get("payload") instanceof NbtTag.ListTag payload ? payload : new NbtTag.ListTag(List.of());
        } else {
            return ids;
        }
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i) instanceof NbtTag.StringTag(String value) && !value.isEmpty()) {
                ids.add(value);
            } else if (list.get(i) instanceof NbtTag.CompoundTag entry && !entry.getString("uid", "").isEmpty()) {
                ids.add(entry.getString("uid", ""));
            }
        }
        return ids;
    }

    private static Range parseSpeedRange(NbtTag.CompoundTag c) {
        NbtTag.CompoundTag range = c.getCompound("speedRange");
        if (range.has("a") || range.has("b")) {
            return new Range(range.getFloat("a", 0), range.getFloat("b", 1));
        }
        return new Range(c.getFloat("rangeA", 0), c.getFloat("rangeB", 1));
    }

    private static VelocityOverLifetime.OrbitalMode parseOrbitalMode(String s) {
        return switch (s) {
            case "LinearVelocity" -> VelocityOverLifetime.OrbitalMode.LINEAR_VELOCITY;
            case "FixedVelocity" -> VelocityOverLifetime.OrbitalMode.FIXED_VELOCITY;
            default -> VelocityOverLifetime.OrbitalMode.ANGULAR_VELOCITY;
        };
    }

    private static List<String> parseInfluenceIds(NbtTag.CompoundTag tag) {
        List<String> ids = new ArrayList<>();
        NbtTag.ListTag uid = tag.getList("uid");
        for (int i = 0; i < uid.size(); i++) {
            if (uid.get(i) instanceof NbtTag.StringTag(String value) && !value.isEmpty()) {
                ids.add(value);
            }
        }
        return ids;
    }

    private static Noise.Quality parseNoiseQuality(String s) {
        return switch (s) {
            case "Noise1D", "NOISE_1D" -> Noise.Quality.NOISE_1D;
            case "Noise3D", "NOISE_3D" -> Noise.Quality.NOISE_3D;
            default -> Noise.Quality.NOISE_2D;
        };
    }

    private static EmissionSetting parseEmission(NbtTag.CompoundTag e) {
        NumberFunction rate = NumberFunctionParser.parse(e.get("emissionRate"), 0.5);
        NumberFunction distanceRate = NumberFunctionParser.parse(e.get("distanceRate"), 0);
        EmissionSetting.Mode mode = "Random".equals(e.getString("emissionMode", "Exacting"))
                ? EmissionSetting.Mode.RANDOM : EmissionSetting.Mode.EXACTING;
        NbtTag.ListTag burstsList = ParseUtil.resolveList(e, "bursts");
        List<EmissionSetting.Burst> bursts = new ArrayList<>();
        for (int i = 0; i < burstsList.size(); i++) {
            if (burstsList.get(i) instanceof NbtTag.CompoundTag b) {
                bursts.add(new EmissionSetting.Burst(b.getInt("time", 0), NumberFunctionParser.parse(b.get("count"), 50),
                        b.getInt("cycles", 1), Math.max(1, b.getInt("interval", 1)), b.getFloat("probability", 1)));
            }
        }
        return new EmissionSetting(rate, distanceRate, mode, bursts);
    }

    private static LightEmission parseLightEmission(NbtTag.CompoundTag le) {
        if (!le.has("_enable")) {
            return LightEmission.DISABLED;
        }
        NbtTag.CompoundTag spot = le.getCompound("spot");
        NbtTag.CompoundTag vol = le.getCompound("volumetric");
        LightEmission.Spot spotCfg = new LightEmission.Spot(spot.getBoolean("_enable", false),
                spot.getFloat("innerAngle", 20f), spot.getFloat("outerAngle", 35f),
                spot.getBoolean("alignToVelocity", true), NbtValues.parseVec3(spot.getList("direction"), 0, -1, 0),
                ValueSpace.parse(spot.getString("space", "Local"), ValueSpace.LOCAL), spot.getString("customSpace", ""));
        return new LightEmission(le.getBoolean("_enable", false), le.getFloat("ratio", 1f), le.getInt("maxLights", 32),
                le.getBoolean("useParticleColor", true), NumberFunctionParser.parse(le.get("color"), -1),
                NumberFunctionParser.parse(le.get("intensity"), 4), NumberFunctionParser.parse(le.get("range"), 4),
                le.getBoolean("alphaAffectsIntensity", true), le.getBoolean("sizeAffectsRange", false),
                le.getBoolean("castShadows", false), le.getFloat("sourceRadius", 0.1f), spotCfg,
                vol.getBoolean("_enable", false), NumberFunctionParser.parse(vol.get("strength"), 1));
    }
}
