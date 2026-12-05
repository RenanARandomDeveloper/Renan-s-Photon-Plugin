package net.renan.photonplugin.viewer.neo.model.setting.motion;

import net.renan.photonplugin.viewer.neo.model.number.NumberFunction;

import java.util.List;

public record CollisionSetting(boolean colliders, Shape shape, float radiusScale, boolean killOnTriggerEnter,
                               Response response, Filters filters, Events events, Advanced advanced) {
    public static final CollisionSetting DEFAULT = new CollisionSetting(true, Shape.BOX, 1f, false, Response.DEFAULT,
            Filters.DEFAULT, Events.DEFAULT, Advanced.DEFAULT);

    public enum Shape {BOX, POINT}

    public enum ColliderFilter {SCENE_ALL, LIST}

    public enum Dedupe {OFF, PER_PARTICLE, PER_EMITTER, PER_GROUP}

    public record Response(NumberFunction dampen, NumberFunction lifetimeLoss, float minKillSpeed, float maxKillSpeed,
                           int maxBounces, int killAfterImpacts, boolean stick) {
        public static final Response DEFAULT = new Response(NumberFunction.constant(0), NumberFunction.constant(0), 0f,
                0f, 0, 0, false);
    }

    public record Filters(ColliderFilter colliderFilter, List<String> colliderList) {
        public static final Filters DEFAULT = new Filters(ColliderFilter.SCENE_ALL, List.of());
    }

    public record Events(float minImpactSpeed, Dedupe dedupe, int cooldown, String group) {
        public static final Events DEFAULT = new Events(0f, Dedupe.OFF, 0, "");
    }

    public record Advanced(int maxContacts, boolean depenetrate, float maxDepenetration) {
        public static final Advanced DEFAULT = new Advanced(4, true, 0.5f);
    }
}
