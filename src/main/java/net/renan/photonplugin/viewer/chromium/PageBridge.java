package net.renan.photonplugin.viewer.chromium;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import net.renan.photonplugin.viewer.common.render.PreviewCamera;

// What the page reports to Java: the WebGL2 context result and its features, frames drawn and the camera mouse gestures. The page makes
// the calls as requests to the PageHost (host/<name>?<JSON arguments>), which hand them to call.
//
// Calls arrive on a Chromium thread: the Listener must not block.
public final class PageBridge {
    private final PreviewCamera camera;
    private final Listener listener;

    public PageBridge(PreviewCamera camera, Listener listener) {
        this.camera = camera;
        this.listener = listener;
    }

    // Throws if the arguments are not what the call takes; the PageHost answers the page with an error. A call it does
    // not know is ignored.
    public void call(String method, String json) {
        JsonArray args = JsonParser.parseString(json).getAsJsonArray();
        switch (method) {
            case "ready" -> listener.ready(args.get(1).getAsString(), args.get(0).getAsString(),
                    args.size() > 3 ? args.get(3).getAsInt() : 0, args.size() > 4 ? args.get(4).getAsString() : "");
            case "unsupported" -> listener.unsupported(args.get(0).getAsString(), args.get(1).getAsString());
            case "failed" -> listener.failed(args.get(0).getAsString());
            case "drawn" -> listener.drawn();
            case "gpuTime" -> listener.gpuTime(args.get(0).getAsLong(), args.get(1).getAsInt() != 0);
            case "orbit" -> camera.orbit(args.get(0).getAsFloat(), args.get(1).getAsFloat());
            case "pan" -> camera.pan(args.get(0).getAsFloat(), args.get(1).getAsFloat());
            case "zoom" -> camera.zoom(args.get(0).getAsFloat());
            case "reset" -> camera.resetView();
            default -> {
            }
        }
    }

    public interface Listener {
        // features: what the page can draw besides the basics (PageChannel.FEATURE_*); note: why one it has left out is
        // not available, or empty.
        void ready(String renderer, String version, int features, String note);

        void unsupported(String reason, String renderer);

        void failed(String reason);

        void drawn();

        // Average GPU time of recent frames, in microseconds. Approximate marks an estimate, not a timer-query measurement.
        void gpuTime(long micros, boolean approximate);
    }
}
