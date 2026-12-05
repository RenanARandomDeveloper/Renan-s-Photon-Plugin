package net.renan.photonplugin.viewer.neo.model.setting;

import net.renan.photonplugin.viewer.neo.model.number.NumberFunction;

public record SubEmitterDef(String fxId, Event event, NumberFunction emitProbability, int tickInterval,
                            boolean inheritColor, boolean inheritSize, boolean inheritRotation,
                            boolean inheritLifetime, boolean inheritDuration, boolean spawnAtContact,
                            boolean alignToNormal, Surface surface) {
    public SubEmitterDef(String fxId, Event event, NumberFunction emitProbability, int tickInterval,
                         boolean inheritColor, boolean inheritSize, boolean inheritRotation,
                         boolean inheritLifetime, boolean inheritDuration) {
        this(fxId, event, emitProbability, tickInterval, inheritColor, inheritSize, inheritRotation, inheritLifetime,
                inheritDuration, false, false, Surface.ANY);
    }

    public enum Event {
        BIRTH, DEATH, COLLISION, FIRST_COLLISION, TICK, TRIGGER_ENTER, TRIGGER_EXIT, UNSUPPORTED;

        public boolean fromContact() {
            return this != BIRTH && this != TICK;
        }
    }

    public enum Surface {ANY, BLOCKS, FLUIDS, ENTITIES, COLLIDERS}
}
