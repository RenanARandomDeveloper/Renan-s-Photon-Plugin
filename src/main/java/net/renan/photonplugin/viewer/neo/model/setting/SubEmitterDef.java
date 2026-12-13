package net.renan.photonplugin.viewer.neo.model.setting;

import net.renan.photonplugin.viewer.neo.model.number.NumberFunction;

// One sub-emitter entry. It plays either another effect (fxId) or, in Photon, an object of the same effect
// (hierarchyTargetId: that object and what hangs under it is a template which only plays when spawned).
// followParent keeps a Birth sub-emitter stuck to its particle, alignToVelocity turns it to the particle's heading,
// shareMaxParticles makes the copies share the template's particle cap. inheritMode Particle applies the inherited
// colour / size / rotation / remaining lifetime to each particle the sub-emitter spawns; Emitter (what older files are
// stamped with) changes the sub-emitter itself.
public record SubEmitterDef(String fxId, Event event, NumberFunction emitProbability, int tickInterval,
                            boolean inheritColor, boolean inheritSize, boolean inheritRotation,
                            boolean inheritLifetime, boolean inheritDuration, boolean spawnAtContact,
                            boolean alignToNormal, Surface surface, String hierarchyTargetId, boolean followParent,
                            boolean alignToVelocity, boolean shareMaxParticles, boolean particleInherit,
                            boolean legacyDuration) {
    public static final String HIERARCHY_KEY_PREFIX = "\u0000hierarchy:";

    public SubEmitterDef(String fxId, Event event, NumberFunction emitProbability, int tickInterval,
                         boolean inheritColor, boolean inheritSize, boolean inheritRotation,
                         boolean inheritLifetime, boolean inheritDuration, boolean spawnAtContact,
                         boolean alignToNormal, Surface surface) {
        this(fxId, event, emitProbability, tickInterval, inheritColor, inheritSize, inheritRotation, inheritLifetime,
                inheritDuration, spawnAtContact, alignToNormal, surface, null, false, false, false, false, false);
    }

    public SubEmitterDef(String fxId, Event event, NumberFunction emitProbability, int tickInterval,
                         boolean inheritColor, boolean inheritSize, boolean inheritRotation,
                         boolean inheritLifetime, boolean inheritDuration) {
        this(fxId, event, emitProbability, tickInterval, inheritColor, inheritSize, inheritRotation, inheritLifetime,
                inheritDuration, false, false, Surface.ANY);
    }

    public boolean isHierarchy() {
        return hierarchyTargetId != null && !hierarchyTargetId.isEmpty();
    }

    public boolean hasTarget() {
        return isHierarchy() || fxId != null;
    }

    /**
     * What the scene's effect resolver is asked for: the other effect's id, or a hierarchy template marker.
     */
    public String resolverKey() {
        return isHierarchy() ? HIERARCHY_KEY_PREFIX + hierarchyTargetId : fxId;
    }

    public enum Event {
        BIRTH, DEATH, COLLISION, FIRST_COLLISION, TICK, TRIGGER_ENTER, TRIGGER_EXIT, UNSUPPORTED;

        public boolean fromContact() {
            return this != BIRTH && this != TICK;
        }

        public boolean isTrigger() {
            return this == TRIGGER_ENTER || this == TRIGGER_EXIT;
        }
    }

    public enum Surface {ANY, BLOCKS, FLUIDS, ENTITIES, COLLIDERS}
}
