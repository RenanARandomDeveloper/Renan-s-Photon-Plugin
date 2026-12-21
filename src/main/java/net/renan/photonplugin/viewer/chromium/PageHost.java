package net.renan.photonplugin.viewer.chromium;

import org.cef.CefApp;
import org.cef.browser.CefBrowser;
import org.cef.callback.CefCallback;
import org.cef.callback.CefResourceReadCallback;
import org.cef.callback.CefResourceSkipCallback;
import org.cef.handler.CefResourceHandler;
import org.cef.misc.BoolRef;
import org.cef.misc.IntRef;
import org.cef.misc.LongRef;
import org.cef.misc.StringRef;
import org.cef.network.CefRequest;
import org.cef.network.CefResponse;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

// Serves the open viewers' PageChannels to their pages, from memory. The page asks http://photonfx/hello for its
// token and then, with it:
//   <token>/frame?since=N    first frame newer than N, answered when there is one
//   <token>/state?since=N    what the page should show, answered when it is newer than N
//   <token>/host/<name>?<args>   a call of the page to Java (PageBridge), args as URL-encoded JSON
//   <token>/res/<n>          a frame resource
// It is a Chromium scheme handler, so no socket is opened. The unguessable token keeps other pages from reading
// frames.
public final class PageHost {
    private static final String SCHEME = "http";
    private static final String HOST = "photonfx";
    private static final String ORIGIN = SCHEME + "://" + HOST + '/';
    private static final String HELLO = ORIGIN + "hello";
    private static final String FRAME = "frame?since=";
    private static final String STATE = "state?since=";
    private static final String CALL = "host/";
    private static final String RESOURCE = "res/";
    private static final Map<String, PageChannel> CHANNELS = new ConcurrentHashMap<>();
    private static boolean installed;

    private PageHost() {
    }

    // Chromium must already be up, which happens as soon as an MCreator WebView exists.
    public static synchronized void register(PageChannel channel) {
        if (!installed) {
            if (!CefApp.getInstance().registerSchemeHandlerFactory(SCHEME, HOST, (browser, frame, scheme, request) -> new Handler(browser))) {
                throw new GpuUnsupportedException("Chromium refused the " + ORIGIN + " scheme handler");
            }
            installed = true;
        }
        CHANNELS.put(channel.token(), channel);
    }

    public static void unregister(PageChannel channel) {
        CHANNELS.remove(channel.token());
        channel.close();
    }

    // The channel whose viewer holds the browser that sent the request, or null.
    private static PageChannel channelOf(CefBrowser browser) {
        try {
            java.awt.Component page = browser == null ? null : browser.getUIComponent();
            for (PageChannel channel : CHANNELS.values()) {
                if (channel.owns(page)) {
                    return channel;
                }
            }
        } catch (RuntimeException unknown) {
            // the browser is going away
        }
        return null;
    }

    // One request: answered immediately or, if there is nothing to answer with yet, when there is.
    //
    // Works with both JCEF generations: it implements processRequest and readResponse, which every version has, and the
    // open, read and skip of newer versions (JetBrains Runtime 25) just hand the call back to them. Those three have no
    // @Override so the class also compiles against the older interface, where they are never called.
    @SuppressWarnings("deprecation")
    private static final class Handler implements CefResourceHandler {
        private final CefBrowser browser;
        private volatile byte[] body = new byte[0];
        private volatile int length;
        private volatile int status = 404;
        private int offset;
        private PageChannel channel;
        private Object waiting;
        // The frame the body is read from: referenced until it has been read out (or the request is canceled), so it
        // is not rewritten for a later frame meanwhile.
        private FrameBuffer held;

        Handler(CefBrowser browser) {
            this.browser = browser;
        }

        @Override
        public boolean processRequest(CefRequest request, CefCallback callback) {
            String url = request.getURL();
            if (url.equals(HELLO)) {
                PageChannel own = channelOf(browser);
                answer(own == null ? 404 : 200, own == null ? null : own.token().getBytes(StandardCharsets.UTF_8), callback);
                return true;
            }
            int slash = url.startsWith(ORIGIN) ? url.indexOf('/', ORIGIN.length()) : -1;
            if (slash < 0) {
                return false;
            }
            channel = CHANNELS.get(url.substring(ORIGIN.length(), slash));
            String what = url.substring(slash + 1);
            if (channel == null) {
                answer(404, null, callback);
                return true;
            }
            try {
                if (what.startsWith(FRAME)) {
                    long since = Long.parseLong(what.substring(FRAME.length()));
                    Consumer<FrameBuffer> ready = frame -> answerFrame(frame, callback);
                    waiting = ready;
                    channel.await(since, ready);
                } else if (what.startsWith(STATE)) {
                    long since = Long.parseLong(what.substring(STATE.length()));
                    Consumer<byte[]> ready = state -> answer(state == null ? 204 : 200, state, callback);
                    waiting = ready;
                    channel.awaitState(since, ready);
                } else if (what.startsWith(CALL)) {
                    int query = what.indexOf('?');
                    String method = what.substring(CALL.length(), query < 0 ? what.length() : query);
                    channel.call(method, query < 0 ? "[]" : URLDecoder.decode(what.substring(query + 1), StandardCharsets.UTF_8));
                    answer(204, null, callback);
                } else {
                    byte[] resource = what.startsWith(RESOURCE) ? channel.resource(what.substring(RESOURCE.length())) : null;
                    answer(resource == null ? 404 : 200, resource, callback);
                }
            } catch (RuntimeException malformed) {
                // a number or arguments that are not what they should be
                answer(400, null, callback);
            }
            return true;
        }

        private void answer(int status, byte[] body, CefCallback callback) {
            this.body = body == null ? new byte[0] : body;
            this.length = this.body.length;
            this.status = status;
            callback.Continue();
        }

        // Takes over the reference the channel handed out.
        private void answerFrame(FrameBuffer frame, CefCallback callback) {
            if (frame == null) {
                answer(204, null, callback);
                return;
            }
            synchronized (this) {
                held = frame;
            }
            body = frame.array();
            length = frame.length();
            status = 200;
            callback.Continue();
        }

        private void releaseFrame() {
            FrameBuffer frame;
            synchronized (this) {
                frame = held;
                held = null;
            }
            if (frame != null) {
                frame.release();
            }
        }

        @Override
        public void getResponseHeaders(CefResponse response, IntRef responseLength, StringRef redirectUrl) {
            response.setMimeType("application/octet-stream");
            response.setStatus(status);
            response.setHeaderByName("Access-Control-Allow-Origin", "*", true);
            response.setHeaderByName("Cache-Control", "no-store", true);
            responseLength.set(length);
        }

        @Override
        public boolean readResponse(byte[] dataOut, int bytesToRead, IntRef bytesRead, CefCallback callback) {
            int n = Math.min(bytesToRead, length - offset);
            if (n <= 0) {
                releaseFrame();
                return false;
            }
            System.arraycopy(body, offset, dataOut, 0, n);
            offset += n;
            if (offset >= length) {
                releaseFrame();
            }
            bytesRead.set(n);
            return true;
        }

        public boolean open(CefRequest request, BoolRef handleRequest, CefCallback callback) {
            handleRequest.set(false);
            return false; // "not handled here": JCEF calls processRequest
        }

        public boolean read(byte[] dataOut, int bytesToRead, IntRef bytesRead, CefResourceReadCallback callback) {
            bytesRead.set(-1);
            return false; // "not handled here": JCEF calls readResponse
        }

        public boolean skip(long bytesToSkip, LongRef bytesSkipped, CefResourceSkipCallback callback) {
            bytesSkipped.set(-2); // ERR_FAILED: the page never sends Range requests
            return false;
        }

        @Override
        public void cancel() {
            if (channel != null && waiting != null) {
                channel.cancel(waiting);
            }
            releaseFrame();
        }
    }
}
