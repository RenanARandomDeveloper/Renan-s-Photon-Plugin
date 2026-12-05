package net.renan.photonplugin.viewer.forge.particle;

import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.common.model.IMaterial;
import net.renan.photonplugin.viewer.common.model.UvRect;
import net.renan.photonplugin.viewer.common.render.RenderItem;
import net.renan.photonplugin.viewer.forge.config.ForgeConfig.BeamCfg;
import net.renan.photonplugin.viewer.forge.object.FEmitter;
import net.renan.photonplugin.viewer.forge.sim.FCtx;
import net.renan.photonplugin.viewer.forge.support.FUtil;

import java.util.Random;

public final class FBeam extends FParticle {
    public final FEmitter emitter;
    public final BeamCfg config;

    public float r = 1, g = 1, b = 1, a = 1;
    public float ro = 1, go = 1, bo = 1, ao = 1;

    public FBeam(FEmitter emitter, BeamCfg config, Random random) {
        super(random);
        this.emitter = emitter;
        this.config = config;
        delay = config.startDelay;
        update();
        updateOrigin();
    }

    public float getT(float partial) {
        return emitter.getT(partial);
    }

    @Override
    public void tick() {
        if (delay > 0) {
            delay--;
            return;
        }
        updateOrigin();
        update();
    }

    private void updateOrigin() {
        ro = r;
        go = g;
        bo = b;
        ao = a;
    }

    private void update() {
        int color = (int) config.color.get(emitter.t, () -> getMemRandom("color"));
        r = FUtil.red(color);
        g = FUtil.green(color);
        b = FUtil.blue(color);
        a = FUtil.alpha(color);
    }

    private float[] getRealColor(float partial) {
        float[] e = emitter.rgba();
        return new float[]{e[0] * FUtil.lerp(partial, ro, r), e[1] * FUtil.lerp(partial, go, g),
                e[2] * FUtil.lerp(partial, bo, b), e[3] * FUtil.lerp(partial, ao, a)};
    }

    private int getRealLight(float partial) {
        if (config.renderer.bloomEffect) {
            return FUtil.FULL_BRIGHT;
        }
        if (config.lights.enable) {
            float t = getT(partial);
            int sky = (int) config.lights.skyLight.get(t, () -> getMemRandom("sky-light"));
            int block = (int) config.lights.blockLight.get(t, () -> getMemRandom("block-light"));
            return sky << 20 | block << 4;
        }
        return FUtil.FULL_BRIGHT;
    }

    private UvRect getRealUVs(float partial) {
        return config.uvAnimation.enable ? uvCell(config.uvAnimation, getT(partial)) : UvRect.FULL;
    }

    @Override
    public Object renderKey() {
        return config;
    }

    @Override
    public void gather(FCtx ctx) {
        if (delay > 0 || !emitter.isVisible()) {
            return;
        }
        IMaterial material = config.material.material;
        if (material == null) {
            return;
        }
        float partial = ctx.partial;
        Vec3 from = emitter.transform.position();
        Vec3 end = from.copy().add(emitter.transform.localToWorld().transformDirection(config.end));
        float offset = -(float) config.emitRate.get(getT(partial), () -> getMemRandom("emit"));
        UvRect uvs = getRealUVs(partial);
        float halfWidth = (float) config.width.get(getT(partial), () -> getMemRandom("width"));
        float[] color = getRealColor(partial);
        int argb = FUtil.argb(color[0], color[1], color[2], color[3]);
        UvRect uv = new UvRect(uvs.u0() + offset, uvs.v0(), uvs.u1() + offset, uvs.v1());
        float depth = ctx.distance(from.copy().add(end).mul(0.5f));
        int light = getRealLight(partial);

        ctx.items.add(new RenderItem.RibbonSegmentItem(from, end, halfWidth * 2f, halfWidth * 2f, argb, argb, FUtil.blockOf(light), FUtil.skyOf(light), material,
                config.material.blendMode, uv, FCtx.settings(config.renderer, config.material), null, null, depth));
    }
}
