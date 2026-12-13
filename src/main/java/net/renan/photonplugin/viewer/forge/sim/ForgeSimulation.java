package net.renan.photonplugin.viewer.forge.sim;

import net.renan.photonplugin.viewer.common.math.Quat;
import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.common.render.Java2DFxRenderer;
import net.renan.photonplugin.viewer.common.render.PreviewCamera;
import net.renan.photonplugin.viewer.common.render.RenderItem;
import net.renan.photonplugin.viewer.common.render.ground.GroundForecast;
import net.renan.photonplugin.viewer.common.sim.GroundForecaster;
import net.renan.photonplugin.viewer.common.sim.GroundProbe;
import net.renan.photonplugin.viewer.common.sim.PreviewSimulation;
import net.renan.photonplugin.viewer.forge.config.ForgeConfig.ForgeScene;
import net.renan.photonplugin.viewer.forge.config.ForgeConfig.FxData;
import net.renan.photonplugin.viewer.forge.object.FObject;
import net.renan.photonplugin.viewer.forge.object.FParticleEmitter;
import net.renan.photonplugin.viewer.forge.support.FCollision;

import java.awt.*;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

// Plays a Forge effect. Its objects run in whole ticks and live in the active list; the ones created during a tick wait
// in pending and join the list when the tick ends.
public final class ForgeSimulation implements PreviewSimulation {
    private static final int MAX_SUB_DEPTH = 4;
    private static final int MAX_SUB_RUNTIMES = 400;
    private static final int MAX_STEPS_PER_CALL = 200_000;

    // The only thing particles collide with: a flat floor 11 blocks wide with its top at y = 0, standing in for the
    // world.
    private static final FCollision.Box FLOOR = new FCollision.Box(-5.5, -1, -5.5, 5.5, 0, 5.5);
    private final ForgeScene scene;
    private final FCollision collision = new FCollision(FLOOR);
    // The effect plays one block above the floor.
    private final Vec3 rootPosition = new Vec3(0, 1, 0);
    private final List<FObject> active = new ArrayList<>();
    private final List<FObject> pending = new ArrayList<>();
    private final GroundForecaster ground = new GroundForecaster(this::newProbe);
    private long baseSeed;
    private Random seedSource;
    private FRuntime main;
    private int subRuntimes;
    private int tickCount;
    private float partial;
    private boolean collisionEnabled = true;
    private boolean autoRestart = true;

    public ForgeSimulation(ForgeScene scene, long baseSeed) {
        this.scene = scene;
        this.baseSeed = baseSeed;
        restart();
    }

    public long nextSeed() {
        return seedSource.nextLong();
    }

    public void add(FObject object) {
        pending.add(object);
    }

    public FCollision collision() {
        return collisionEnabled ? collision : null;
    }

    // Creates the runtime of a sub-effect by name; returns null if it does not exist, if it exceeds the maximum depth
    // or if the maximum number of live runtimes already exists.
    public FRuntime createSubRuntime(String name, int depth) {
        FxData data = scene.subs.get(name);
        if (data == null || depth > MAX_SUB_DEPTH || subRuntimes >= MAX_SUB_RUNTIMES) {
            return null;
        }
        subRuntimes++;
        return new FRuntime(this, data, depth);
    }

    public void setCollisionEnabled(boolean enabled) {
        this.collisionEnabled = enabled;
    }

    public void setAutoRestart(boolean autoRestart) {
        this.autoRestart = autoRestart;
    }

    @Override
    public synchronized void restart() {
        seedSource = new Random(baseSeed);
        active.clear();
        pending.clear();
        subRuntimes = 0;
        tickCount = 0;
        partial = 0;
        main = new FRuntime(this, scene.main, 0);
        main.root.transform.setLocal(rootPosition, Quat.identity(), new Vec3(1, 1, 1));
        main.emmit();
    }

    @Override
    // Advances in whole ticks, keeping the leftover fraction for the next frame (to interpolate the drawing); the
    // number of steps per call is limited, and it restarts on its own when finished if autoRestart is on.
    public synchronized void tick(float ticks) {
        float acc = partial + Math.max(0f, ticks);
        int steps = 0;
        while (acc >= 1f && steps < MAX_STEPS_PER_CALL) {
            step();
            tickCount++;
            acc -= 1f;
            steps++;
            if (autoRestart && finished()) {
                restart();
            }
        }
        partial = Math.min(acc, 0.9999f);
    }

    @Override
    // Photon's non-forced remove on every object: emitters stop emitting and what they already showed finishes on its
    // own.
    public synchronized void windDown() {
        active.forEach(object -> object.remove(false));
        pending.forEach(object -> object.remove(false));
    }

    @Override
    public synchronized void simulateTo(float targetTicks) {
        restart();
        tick(PreviewSimulation.clampSeek(targetTicks));
    }

    @Override
    public long seed() {
        return baseSeed;
    }

    @Override
    public void setSeed(long seed) {
        this.baseSeed = seed;
        ground.reset();
    }

    @Override
    public synchronized float playbackTime() {
        return tickCount + partial;
    }

    @Override
    public synchronized int particleCount() {
        int count = 0;
        for (FObject object : active) {
            if (object instanceof FParticleEmitter emitter) {
                count += emitter.tileCount();
            }
        }
        return count;
    }

    // Ground prediction probe: runs a copy of this simulation (same seed, no automatic restart) to measure how far the
    // effect reaches.
    private GroundProbe newProbe() {
        ForgeSimulation copy = new ForgeSimulation(scene, baseSeed);
        copy.setAutoRestart(false);
        copy.setCollisionEnabled(collisionEnabled);
        PreviewCamera probeCamera = new PreviewCamera();
        return new GroundProbe(() -> copy.tick(1f), copy::isFinished, () -> copy.gatherItems(probeCamera));
    }

    @Override
    public GroundForecast predictGround() {
        return ground.predict();
    }

    @Override
    public boolean groundForecastReady() {
        return ground.ready();
    }

    @Override
    public synchronized void advanceGroundForecast() {
        ground.advance();
    }

    private synchronized boolean isFinished() {
        return finished();
    }

    private synchronized List<RenderItem> gatherItems(PreviewCamera camera) {
        FCtx ctx = new FCtx(camera, partial);
        for (FObject object : active) {
            object.gather(ctx);
        }
        return ctx.items;
    }

    @Override
    public synchronized void render(Java2DFxRenderer renderer, Graphics2D g2, int width, int height, PreviewCamera camera) {
        FCtx ctx = new FCtx(camera, partial);
        for (FObject object : active) {
            object.gather(ctx);
        }
        renderer.setGroundForecast(ground.advance());
        renderer.renderItems(g2, width, height, ctx.items, camera);
    }

    // One tick: advances each active object and removes those that died (releasing the owner runtime's counter); only
    // then do the objects created in this tick enter the active list.
    private void step() {
        Iterator<FObject> iterator = active.iterator();
        while (iterator.hasNext()) {
            FObject object = iterator.next();
            object.tick();
            if (!object.isAlive()) {
                iterator.remove();
                FRuntime owner = object.runtime;
                if (--owner.live == 0 && owner.depth > 0) {
                    subRuntimes--;
                }
            }
        }
        if (!pending.isEmpty()) {
            active.addAll(pending);
            pending.clear();
        }
    }

    private boolean finished() {
        return active.isEmpty() && pending.isEmpty();
    }
}
