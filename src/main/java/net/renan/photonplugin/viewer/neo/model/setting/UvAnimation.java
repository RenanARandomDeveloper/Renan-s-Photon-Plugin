package net.renan.photonplugin.viewer.neo.model.setting;

import net.renan.photonplugin.viewer.common.model.UvRect;
import net.renan.photonplugin.viewer.neo.model.number.NumberFunction;
import net.renan.photonplugin.viewer.neo.model.number.Range;
import net.renan.photonplugin.viewer.neo.sim.MemRandom;

import java.util.List;

// Port of Photon's UVAnimationSetting. The frame blend (next cell + blend factor) only feeds shader graphs, so
// a plain texture is drawn with the current cell, like before.
public record UvAnimation(boolean enable, int tilesX, int tilesY, Animation animation,
                          NumberFunction frameOverTime, NumberFunction startFrame, float cycle,
                          Mode mode, RowMode rowMode, int rowIndex, TimeMode timeMode, float fps, Range speedRange,
                          boolean legacyChannels, boolean applyToUV0, List<UvRect> sprites) {
    // Photon's field defaults, i.e. a v10 file that does not store the key
    public static final Range DEFAULT_SPEED_RANGE = new Range(0f, 1f);

    public UvAnimation {
        sprites = sprites == null ? List.of() : sprites;
        speedRange = speedRange == null ? DEFAULT_SPEED_RANGE : speedRange;
    }

    public UvRect getUvs(double t, MemRandom mem) {
        return getUvs(t, mem, 0f, (float) t);
    }

    // speedBps: the particle's speed in blocks per second (Speed mode); ageSeconds: its age (FPS mode)
    public UvRect getUvs(double t, MemRandom mem, float speedBps, float ageSeconds) {
        float start = (float) startFrame.get(t, mem.of("uv-startFrame"));
        // Lifetime keeps the pre-V9 (int) truncation (it only differs below zero); the new modes floor
        boolean truncate = timeMode == TimeMode.LIFETIME;
        if (mode == Mode.SPRITES) {
            int count = sprites.size();
            if (count <= 0) {
                return UvRect.FULL;
            }
            float currentFrame = computeFrame(start, count, t, mem, speedBps, ageSeconds);
            int baseIdx = truncate ? (int) currentFrame : (int) Math.floor(currentFrame);
            int f0 = timeMode == TimeMode.SPEED ? Math.max(0, Math.min(baseIdx, count - 1)) : Math.floorMod(baseIdx, count);
            return sprites.get(f0);
        }
        int tx = Math.max(1, tilesX);
        int ty = Math.max(1, tilesY);
        float cellU = 1f / tx;
        float cellV = 1f / ty;
        int frameCount = animation == Animation.WHOLE_SHEET ? tx * ty : tx;
        float currentFrame = computeFrame(start, frameCount, t, mem, speedBps, ageSeconds);
        int baseIdx = truncate ? (int) currentFrame : (int) Math.floor(currentFrame);
        int frame = timeMode == TimeMode.SPEED ? Math.max(0, Math.min(baseIdx, frameCount - 1))
                : Math.floorMod(baseIdx, frameCount);
        float u0;
        float v0;
        if (animation == Animation.WHOLE_SHEET) {
            u0 = (frame % tx) * cellU;
            v0 = (frame / tx) * cellV;
        } else {
            int row = switch (rowMode) {
                case RANDOM -> Math.min(ty - 1, Math.max(0, (int) (mem.get("uv-randomRow") * ty)));
                case CUSTOM -> Math.floorMod(rowIndex, ty);
                // the mesh-index row needs the multi-mesh model source's pick, which the preview does not model
                case MESH_INDEX -> 0;
            };
            u0 = frame * cellU;
            v0 = row * cellV;
        }
        return new UvRect(u0, v0, u0 + cellU, v0 + cellV);
    }

    private float computeFrame(float start, int frameCount, double t, MemRandom mem, float speedBps, float ageSeconds) {
        return switch (timeMode) {
            case LIFETIME -> start + cycle * (float) frameOverTime.get(t, mem.of("uv-frameOverTime"));
            case SPEED -> {
                float a = speedRange.a();
                float b = speedRange.b();
                float norm = b > a ? Math.max(0f, Math.min(1f, (speedBps - a) / (b - a))) : (speedBps >= a ? 1f : 0f);
                yield start + norm * Math.max(0, frameCount - 1);
            }
            case FPS -> start + ageSeconds * Math.max(0f, fps);
        };
    }

    // Whether a model's UV0 is remapped into the frame (Photon's uvChannelMask(model) bit 0)
    public boolean remapsModelUv() {
        return enable && !legacyChannels && applyToUV0;
    }

    public enum Animation {WHOLE_SHEET, SINGLE_ROW}

    public enum Mode {GRID, SPRITES}

    public enum RowMode {RANDOM, CUSTOM, MESH_INDEX}

    public enum TimeMode {LIFETIME, SPEED, FPS}
}
