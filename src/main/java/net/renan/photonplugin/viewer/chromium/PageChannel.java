package net.renan.photonplugin.viewer.chromium;

import javax.swing.*;
import java.awt.*;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

// Link between a viewer's rasterizer and its page: the page pulls frames and resources through the PageHost, and
// only the newest frame is kept. It also carries the page's calls and the state the page long-polls, without
// MCreator's JavaScript bridge (window.cefQuery).
//
// The channel outlives scenes: each new rasterizer adopts it, and late output from a replaced one is discarded.
public final class PageChannel {
    // What the page can do beyond the basics, as it reports when it is ready (a bit per feature). Until it has, it is
    // taken to do none of it.
    public static final int FEATURE_LIGHTING = 1;
    private static final SecureRandom RANDOM = new SecureRandom();
    // Even a page that does not consume frames receives one per second, so a viewer shown again is never stale.
    private static final long HEARTBEAT_NANOS = 1_000_000_000L;
    // 64 random bits that other Chromium pages cannot guess; nextLong does not block, unlike generateSeed
    private final String token = Long.toHexString(RANDOM.nextLong());
    private final Map<String, byte[]> resources = new ConcurrentHashMap<>();
    private final TextureStore textures = new TextureStore();
    private final TintStore tints = new TintStore();
    private final FrameBuffer.Pool buffers = new FrameBuffer.Pool();
    private FrameBuffer frame;
    private long frameSeq;
    private long takenSeq;
    private long publishedAt;
    // What the page's requests say about it: when it last asked, and the newest frame it has drawn (each request names
    // the last frame the page drew). drawnAt is the last time the page drew a newer frame, or a frame was published
    // while it had drawn them all: the moment from which a frame it has not drawn is waiting.
    private long askedAt = System.nanoTime();
    private long drawnSeq;
    private long drawnAt = askedAt;
    private int owner;
    private Consumer<FrameBuffer> waiter;
    private boolean closed;
    // The state the page shows, as JSON, numbered so the page knows whether it has the newest.
    private String state = "{}";
    private long stateSeq;
    private Consumer<byte[]> stateWaiter;
    // The viewer this channel serves: the component of its page and what the page reports to.
    private volatile JComponent view;
    private volatile PageBridge bridge;
    private volatile boolean contacted;
    private volatile int features;

    public void setFeatures(int features) {
        this.features = features;
    }

    boolean pageDraws(int feature) {
        return (features & feature) != 0;
    }

    public String token() {
        return token;
    }

    TextureStore textures() {
        return textures;
    }

    TintStore tints() {
        return tints;
    }

    // A buffer to build the next frame in (holding the caller's reference).
    FrameBuffer newFrame() {
        return buffers.acquire();
    }

    // The newest frame, with a reference the caller must release, or null if there is none.
    synchronized FrameBuffer latest() {
        return frame == null ? null : frame.retain();
    }

    // Ties the channel to its viewer: view holds the page's browser, which is how PageHost knows the page that asks for
    // the token (it is the one inside view), and bridge receives what the page reports.
    public void attach(JComponent view, PageBridge bridge) {
        this.view = view;
        this.bridge = bridge;
    }

    boolean owns(Component component) {
        JComponent own = view;
        return own != null && component != null && SwingUtilities.isDescendingFrom(component, own);
    }

    // Whether anything of the page has reached Java: tells a page that never came up from one that came up and stopped.
    public boolean contacted() {
        return contacted;
    }

    // A call of the page (PageBridge.call). Arrives on a Chromium thread and must not block.
    void call(String method, String json) {
        contacted = true;
        PageBridge target = bridge;
        if (target != null) {
            target.call(method, json);
        }
    }

    // Makes the caller the only rasterizer that publishes and offers, and discards what the previous one offered. The
    // page keeps its cache, so the rasterizer must number frames and resources starting from lastSeq().
    synchronized int adopt() {
        resources.clear();
        takenSeq = frameSeq;
        return ++owner;
    }

    synchronized long lastSeq() {
        return frameSeq;
    }

    synchronized void offer(int by, String name, byte[] data) {
        if (by == owner && !closed) {
            resources.put(name, data);
        }
    }

    // A resource a frame refers to (tex/<id>, tints/<slot>:<id>,<slot>:<id>...) or null if it does not exist.
    byte[] resource(String name) {
        try {
            if (name.startsWith("tex/")) {
                return textures.bytes(Integer.parseInt(name.substring(4)));
            }
            if (name.startsWith("tints/")) {
                String[] pairs = name.substring(6).split("[:,]");
                long[] slotAndId = new long[pairs.length];
                for (int i = 0; i < pairs.length; i++) {
                    slotAndId[i] = Long.parseLong(pairs[i]);
                }
                return slotAndId.length % 2 == 0 ? tints.rows(slotAndId) : null;
            }
        } catch (NumberFormatException notANumber) {
            return null;
        }
        return resources.get(name);
    }

    // Makes data the newest frame (the channel takes a reference of its own; the caller keeps and releases its).
    synchronized void publish(int by, long seq, FrameBuffer data) {
        if (closed || by != owner) {
            return;
        }
        publishedAt = System.nanoTime();
        if (frameSeq <= drawnSeq) {
            drawnAt = publishedAt;
        }
        FrameBuffer replaced = frame;
        frame = data.retain();
        frameSeq = seq;
        if (replaced != null) {
            replaced.release();
        }
        if (waiter != null) {
            Consumer<FrameBuffer> ready = waiter;
            waiter = null;
            takenSeq = seq;
            // the page's open request has just been answered: it now has the stall time to draw and ask again
            askedAt = publishedAt;
            ready.accept(data.retain());
        }
    }

    // Whether the page takes another frame: it has taken the last one or has not received any yet. A page that leaves a
    // frame untaken (slow or off screen) is not fed, except one frame per second.
    synchronized boolean wantsFrame() {
        return frame == null || frameSeq <= takenSeq || System.nanoTime() - publishedAt >= HEARTBEAT_NANOS;
    }

    // Calls ready with the first frame newer than since (right away if there is one; otherwise when it is published) or
    // with null if the channel closes or the page asks again. The frame comes with a reference that ready must release.
    synchronized void await(long since, Consumer<FrameBuffer> ready) {
        contacted = true;
        long now = System.nanoTime();
        askedAt = now;
        if (since > drawnSeq) {
            drawnSeq = since;
            drawnAt = now;
        }
        if (waiter != null) {
            waiter.accept(null);
            waiter = null;
        }
        takenSeq = Math.max(takenSeq, since);
        if (closed) {
            ready.accept(null);
        } else if (frame != null && frameSeq > since) {
            takenSeq = frameSeq;
            ready.accept(frame.retain());
        } else {
            waiter = ready;
        }
    }

    // What the page is told to show (message or scene, paused, on screen, ...), all of it each time something changes.
    // The page applies the newest it gets; being a state and not a series of commands, a page that starts late or is
    // loaded again finds everything it needs.
    public synchronized void state(String json) {
        if (closed || json.equals(state)) {
            return;
        }
        state = json;
        stateSeq++;
        if (stateWaiter != null) {
            Consumer<byte[]> ready = stateWaiter;
            stateWaiter = null;
            ready.accept(stateBody());
        }
    }

    // Like await, for the state: calls ready with it as soon as it is newer than since, or with null if the channel
    // closes or the page asks again.
    synchronized void awaitState(long since, Consumer<byte[]> ready) {
        contacted = true;
        if (stateWaiter != null) {
            stateWaiter.accept(null);
            stateWaiter = null;
        }
        if (closed) {
            ready.accept(null);
        } else if (stateSeq > since) {
            ready.accept(stateBody());
        } else {
            stateWaiter = ready;
        }
    }

    private byte[] stateBody() {
        return ("{\"seq\":" + stateSeq + ",\"state\":" + state + "}").getBytes(StandardCharsets.UTF_8);
    }

    // Whether the page is doing what a working page does while its viewer is on screen: it always has a request open
    // for the next frame (or has asked within the last stallNanos) and it draws the frames it is given. A page that has
    // stopped asking, or keeps asking for a frame it never manages to draw, is stuck, and nothing else tells.
    public synchronized boolean pageResponds(long stallNanos) {
        long now = System.nanoTime();
        boolean asking = waiter != null || now - askedAt < stallNanos;
        boolean drawing = frameSeq <= drawnSeq || now - drawnAt < stallNanos;
        return asking && drawing;
    }

    synchronized void cancel(Object ready) {
        if (waiter == ready) {
            waiter = null;
        }
        if (stateWaiter == ready) {
            stateWaiter = null;
        }
    }

    synchronized void close() {
        closed = true;
        bridge = null;
        if (frame != null) {
            frame.release();
            frame = null;
        }
        if (waiter != null) {
            waiter.accept(null);
            waiter = null;
        }
        if (stateWaiter != null) {
            stateWaiter.accept(null);
            stateWaiter = null;
        }
        resources.clear();
    }
}
