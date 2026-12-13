package net.renan.photonplugin.viewer.neo.sim;

import net.renan.photonplugin.viewer.common.math.Mat4;
import net.renan.photonplugin.viewer.common.math.Quat;
import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.neo.model.scene.Transform;

import java.util.ArrayList;
import java.util.List;

public final class SceneNode {
    public static final String ROOT_ID = "00000000-0000-0000-0000-000000000000";

    public final String id;
    private final Transform authored;
    private final Transform local;
    private final Transform world;
    private final List<SceneNode> children = new ArrayList<>();
    private SceneNode parent;
    private Mat4 localToWorld = Mat4.identity();
    private Mat4 worldToLocal = Mat4.identity();
    // The "self" gate and time scale come from the timeline of the effect the node is in. The "inner" ones come from
    // the timeline of the effect an instance places, and only apply to the instance's own node: this way the two do not
    // mix.
    private boolean selfActive = true;
    private boolean selfVisible = true;
    private float selfTimeScale = 1f;
    private boolean enabled = true;
    private boolean innerActive = true;
    private boolean innerVisible = true;
    private float innerTimeScale = 1f;
    // Set when the node is wound down (Photon's FXObject.windingDown), cleared when a control clip restarts it.
    private boolean windingDown;

    public SceneNode(String id, Transform authored) {
        this.id = id;
        this.authored = authored;
        this.local = new Transform(new Vec3(authored.position()), authored.rotation().copy(), new Vec3(authored.scale()));
        this.world = new Transform(new Vec3(authored.position()), authored.rotation().copy(), new Vec3(authored.scale()));
    }

    private static void copyRotation(Quat from, Quat to) {
        to.x = from.x;
        to.y = from.y;
        to.z = from.z;
        to.w = from.w;
    }

    public void setParent(SceneNode newParent) {
        this.parent = newParent;
        if (newParent != null) {
            newParent.children.add(this);
        }
    }

    public SceneNode parent() {
        return parent;
    }

    public List<SceneNode> children() {
        return children;
    }

    public Transform local() {
        return local;
    }

    public Transform world() {
        return world;
    }

    public Mat4 localToWorld() {
        return localToWorld;
    }

    public Mat4 worldToLocal() {
        return worldToLocal;
    }

    public void setLocalPosition(float x, float y, float z) {
        local.position().set(x, y, z);
    }

    public void setLocalScale(float x, float y, float z) {
        local.scale().set(x, y, z);
    }

    public void setLocalRotation(Quat q) {
        copyRotation(q, local.rotation());
    }

    // Recomputes the world transform of this node and all below it; it has to run on the root after local transforms
    // change. The world scale is just the product of the scales up the chain.
    public void refresh() {
        Mat4 localMatrix = Mat4.fromTRS(local.position(), local.rotation(), local.scale());
        if (parent == null) {
            localToWorld = localMatrix;
            world.position().set(local.position());
            copyRotation(local.rotation(), world.rotation());
            world.scale().set(local.scale());
        } else {
            localToWorld = parent.localToWorld.multiply(localMatrix);
            world.position().set(parent.localToWorld.transformPosition(local.position()));
            copyRotation(parent.world.rotation().multiply(local.rotation()).normalize(), world.rotation());
            world.scale().set(new Vec3(local.scale()).mul(parent.world.scale()));
        }
        worldToLocal = localToWorld.invert();
        for (SceneNode child : children) {
            child.refresh();
        }
    }

    public boolean selfActive() {
        return selfActive;
    }

    public void setSelfActive(boolean value) {
        this.selfActive = value;
    }

    public void setSelfVisible(boolean value) {
        this.selfVisible = value;
    }

    public void setSelfTimeScale(float value) {
        this.selfTimeScale = Math.max(0f, value);
    }

    public void setEnabled(boolean value) {
        this.enabled = value;
    }

    public boolean isEnabledInHierarchy() {
        return enabled && (parent == null || parent.isEnabledInHierarchy());
    }

    public void setInnerGate(boolean active, boolean visible) {
        this.innerActive = active;
        this.innerVisible = visible;
    }

    public void setInnerTimeScale(float value) {
        this.innerTimeScale = Math.max(0f, value);
    }

    public void resetTimelineState() {
        selfActive = true;
        selfVisible = true;
        selfTimeScale = 1f;
        innerActive = true;
        innerVisible = true;
        innerTimeScale = 1f;
        windingDown = false;
    }

    public boolean isWindingDown() {
        return windingDown;
    }

    void markWindingDown() {
        windingDown = true;
    }

    // Active and visible need every ancestor to be so, and the time scale multiplies down the hierarchy.
    public boolean isActive() {
        return enabled && selfActive && innerActive && (parent == null || parent.isActive());
    }

    public boolean isVisible() {
        return enabled && selfVisible && innerVisible && (parent == null || parent.isVisible());
    }

    public float timeScale() {
        return Math.max(0f, selfTimeScale * innerTimeScale) * (parent == null ? 1f : parent.timeScale());
    }

    // Like isActive, but without the inner gate: whether the effect that contains the instance lets it run.
    public boolean isOuterActive() {
        return enabled && selfActive && (parent == null || parent.isActive());
    }

    public float outerTimeScale() {
        return Math.max(0f, selfTimeScale) * (parent == null ? 1f : parent.timeScale());
    }
}
