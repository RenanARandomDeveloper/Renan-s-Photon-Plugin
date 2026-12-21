'use strict';

// The viewer's page: finds its token, long-polls Java for what to show and for frames, and draws them. Everything goes
// through http://photonfx/ (PageHost.java), not window.cefQuery.
(() => {
    const ORIGIN = 'http://photonfx/';
    const OUT_OF_DATE = new Error('out of date');
    const canvas = document.getElementById('view');
    const messageBox = document.getElementById('message');
    const hintBox = document.getElementById('hint');
    const badgeBox = document.getElementById('badge');

    // applied: number of the last frame drawn, sent with each frame request. resume: wakes the pump while the page is
    // hidden.
    const page = {
        base: null,
        running: false,
        failed: false,
        scene: false,
        drawn: false,
        paused: false,
        visible: true,
        applied: 0,
        reportedFrame: false,
        resume: null,
        booted: false
    };

    const renderer = window.PhotonViewerRenderer.create({
        canvas,
        getBase: () => page.base,
        getApplied: () => page.applied,
        setApplied: sequence => {
            page.applied = sequence;
        },
        host,
        onFailure: fail,
        outOfDate: OUT_OF_DATE,
        frameProtocol: window.PhotonFrameProtocol
    });

    const reportedHostErrors = new Set();

    // Upper bound of the wait for an animation frame, so a throttled page never stalls the pump
    const FRAME_GUARD_MILLIS = 100;

    // Awaited after each drawn frame, so Java produces frames no faster than the browser shows them
    function nextAnimationFrame() {
        return new Promise(resolve => {
            let timer = 0;
            const done = () => {
                clearTimeout(timer);
                resolve();
            };
            timer = setTimeout(done, FRAME_GUARD_MILLIS);
            requestAnimationFrame(done);
        });
    }

    // Long-polls frames: 200 carries a new frame, 204 means there is none for this request
    async function pump() {
        while (page.running) {
            if (!page.visible) {
                await new Promise(resolve => {
                    page.resume = resolve;
                });
                continue;
            }
            try {
                const response = await fetch(page.base + 'frame?since=' + page.applied, {cache: 'no-store'});
                if (response.status === 200) {
                    await renderer.draw(await response.arrayBuffer());
                    page.drawn = true;
                    refresh();
                    renderer.reportGpuTime();
                    if (!page.reportedFrame) {
                        page.reportedFrame = true;
                        host('drawn');
                    }
                    await nextAnimationFrame();
                } else if (response.status !== 204) {
                    fail('frame request failed: HTTP ' + response.status);
                }
            } catch (error) {
                // a resource of this frame is already gone: skip to a newer frame
                if (error === OUT_OF_DATE) {
                    await new Promise(resolve => setTimeout(resolve, 30));
                } else {
                    fail(String(error && error.message || error));
                }
            }
        }
    }

    // Calls Java (PageBridge.java). After a failure only the failure reports still go out.
    function host(method, ...args) {
        if (page.base === null || (page.failed && method !== 'failed' && method !== 'unsupported')) {
            return;
        }
        fetch(page.base + 'host/' + method + '?' + encodeURIComponent(JSON.stringify(args)), {cache: 'no-store'})
            .then(response => {
                if (!response.ok) {
                    throw new Error('HTTP ' + response.status);
                }
                reportedHostErrors.delete(method);
            })
            .catch(error => {
                // one report per method until it succeeds again
                if (reportedHostErrors.has(method)) {
                    return;
                }
                reportedHostErrors.add(method);
                const reason = 'host.' + method + ' failed: ' + String(error && error.message || error);
                if (method !== 'failed' && !page.failed) {
                    fail(reason);
                } else {
                    console.error('Photon FX viewer: ' + reason);
                }
            });
    }

    function wakePump() {
        if (page.resume !== null) {
            const wake = page.resume;
            page.resume = null;
            wake();
        }
    }

    function fail(reason) {
        if (!page.failed) {
            page.failed = true;
            page.running = false;
            wakePump();
            console.error('Photon FX viewer (WebGL2): ' + reason);
            host('failed', reason);
        }
    }

    function refresh() {
        canvas.classList.toggle('hidden', !(page.scene && page.drawn));
        hintBox.classList.toggle('off', !page.scene);
        badgeBox.classList.toggle('off', !(page.scene && page.paused));
    }

    const delay = milliseconds => new Promise(resolve => setTimeout(resolve, milliseconds));

    // Runs on the first state, which says whether software WebGL is accepted
    function boot(state) {
        hintBox.textContent = state.hint;
        badgeBox.textContent = state.badge;
        let result;
        try {
            result = renderer.init(state.software);
        } catch (error) {
            result = {ok: false, reason: String(error && error.message || error)};
        }
        if (!result.ok) {
            page.failed = true;
            host('unsupported', result.reason, result.renderer || '', result.version || '');
            return false;
        }
        window.PhotonViewerInput.attach(canvas, host);
        page.running = true;
        host('ready', result.version, result.renderer, result.maxTexture, result.features, result.note);
        pump();
        return true;
    }

    function apply(state) {
        page.paused = state.paused;
        page.visible = state.visible;
        page.scene = state.scene;
        if (!state.scene) {
            page.drawn = false;
        }
        messageBox.textContent = state.scene ? '' : state.message;
        if (!page.booted) {
            page.booted = true;
            if (!boot(state)) {
                return;
            }
        }
        refresh();
        if (page.visible) {
            wakePump();
        }
    }

    // Long-polls the whole state to show, so a late or reloaded page needs no past commands
    async function watchState() {
        let seen = 0;
        let retries = 0;
        while (!page.failed) {
            let response;
            try {
                response = await fetch(page.base + 'state?since=' + seen, {cache: 'no-store'});
                retries = 0;
            } catch (error) {
                const reason = String(error && error.message || error);
                retries++;
                if (retries === 1) {
                    console.warn('Photon FX viewer: state request failed; retrying: ' + reason);
                }
                if (retries >= 10) {
                    fail('state request failed after ' + retries + ' attempts: ' + reason);
                    break;
                }
                await delay(500);
                continue;
            }

            if (response.status === 200) {
                try {
                    const update = await response.json();
                    apply(update.state);
                    seen = update.seq;
                } catch (error) {
                    fail('state update failed: ' + String(error && error.message || error));
                }
            } else if (response.status === 204) {
                await delay(50);
            } else {
                fail('state request failed: HTTP ' + response.status);
            }
        }
    }

    function start(token) {
        if (page.base !== null) {
            return;
        }
        page.base = ORIGIN + token + '/';
        watchState();
    }

    // The page asks for its token; Java also calls photonView.start as a fallback, and only the first one counts
    async function hello() {
        try {
            const response = await fetch(ORIGIN + 'hello', {cache: 'no-store'});
            if (response.ok) {
                start(await response.text());
            }
        } catch (error) {
            // ignored: Java's script starts the page
        }
    }

    window.photonView = {start};
    hello();
})();