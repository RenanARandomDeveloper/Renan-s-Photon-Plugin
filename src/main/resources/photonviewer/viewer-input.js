'use strict';

(() => {
    function listenToInput(canvas, host) {
        let last = null;
        let dx = 0, dy = 0, panning = false, queued = false;
        // Drag distances are accumulated and sent at most once per animation frame
        const flush = () => {
            queued = false;
            if (dx !== 0 || dy !== 0) {
                host(panning ? 'pan' : 'orbit', panning ? dx : -dx, dy);
                dx = dy = 0;
            }
        };
        canvas.addEventListener('pointerdown', event => {
            canvas.setPointerCapture(event.pointerId);
            last = [event.clientX, event.clientY];
        });
        canvas.addEventListener('pointermove', event => {
            if (last === null || event.buttons === 0) {
                return;
            }
            const nowPanning = event.shiftKey || (event.buttons & 2) !== 0;
            // send what was dragged in the previous mode before switching
            if (nowPanning !== panning) {
                flush();
                panning = nowPanning;
            }
            dx += event.clientX - last[0];
            dy += event.clientY - last[1];
            last = [event.clientX, event.clientY];
            if (!queued) {
                queued = true;
                requestAnimationFrame(flush);
            }
        });
        const release = event => {
            flush();
            last = null;
            if (canvas.hasPointerCapture(event.pointerId)) {
                canvas.releasePointerCapture(event.pointerId);
            }
        };
        canvas.addEventListener('pointerup', release);
        canvas.addEventListener('pointercancel', release);
        canvas.addEventListener('wheel', event => {
            event.preventDefault();
            host('zoom', Math.sign(event.deltaY));
        }, {passive: false});
        canvas.addEventListener('dblclick', () => host('reset'));
        canvas.addEventListener('contextmenu', event => event.preventDefault());
    }


    window.PhotonViewerInput = Object.freeze({attach: listenToInput});
})();
