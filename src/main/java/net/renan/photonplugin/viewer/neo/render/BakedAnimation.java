package net.renan.photonplugin.viewer.neo.render;

import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.neo.model.mesh.ObjMesh;
import net.renan.photonplugin.viewer.neo.model.skin.AnimationClip;
import net.renan.photonplugin.viewer.neo.model.skin.SkinDeformer;
import net.renan.photonplugin.viewer.neo.model.skin.SkinnedModel;

import java.util.ArrayList;
import java.util.List;

// A clip of a skinned model deformed at a fixed number of frames. Each frame is computed the first time it is needed
// and kept; pose() picks the frame for a phase from 0 to 1, and can blend it with the next one.
final class BakedAnimation {
    private final SkinnedModel model;
    private final AnimationClip clip;
    private final int frames;
    private final float duration;
    private final SkinDeformer deformer;
    private final List<ObjMesh.Triangle>[] poses;

    @SuppressWarnings({"unchecked", "rawtypes"})
    BakedAnimation(SkinnedModel model, AnimationClip clip, int frames) {
        this.model = model;
        this.clip = clip;
        this.frames = Math.max(1, frames);
        this.duration = clip == null ? 0f : clip.duration();
        this.deformer = new SkinDeformer(model.skeleton());
        this.poses = new List[this.frames + 1];
    }

    private static ObjMesh.Vertex mix(ObjMesh.Vertex a, ObjMesh.Vertex b, float t) {
        Vec3 position = new Vec3(a.position()).lerp(b.position(), t);
        Vec3 normal = new Vec3(a.normal()).lerp(b.normal(), t);
        if (normal.lengthSquared() > 1e-12f) {
            normal.normalize();
        } else {
            normal = new Vec3(a.normal());
        }
        return new ObjMesh.Vertex(position, a.u(), a.v(), normal);
    }

    private List<ObjMesh.Triangle> frame(int index) {
        List<ObjMesh.Triangle> pose = poses[index];
        if (pose == null) {
            deformer.pose(clip, duration * index / frames);
            pose = deformer.deform(model.triangles());
            poses[index] = pose;
        }
        return pose;
    }

    // Without interpolation the pose is the one of the frame the phase is in.
    List<ObjMesh.Triangle> pose(float phase, boolean interpolate) {
        float cursor = Math.max(0f, Math.min(1f, phase)) * frames;
        int frame = Math.max(0, Math.min((int) cursor, frames - 1));
        float blend = cursor - frame;
        if (!interpolate) {
            blend = blend >= 1f ? 1f : 0f;
        }
        List<ObjMesh.Triangle> base = frame(frame);
        if (blend <= 0f) {
            return base;
        }
        List<ObjMesh.Triangle> next = frame(frame + 1);
        if (blend >= 1f) {
            return next;
        }
        List<ObjMesh.Triangle> out = new ArrayList<>(base.size());
        for (int i = 0; i < base.size(); i++) {
            ObjMesh.Triangle a = base.get(i);
            ObjMesh.Triangle b = next.get(i);
            out.add(new ObjMesh.Triangle(mix(a.a(), b.a(), blend), mix(a.b(), b.b(), blend), mix(a.c(), b.c(), blend),
                    null, 1f, a.submesh()));
        }
        return out;
    }
}
