'use strict';

// Averages the GPU time per frame (EXT_disjoint_timer_query_webgl2) and reports it as host('gpuTime', microseconds,
// 0), or -1 once if it cannot be measured
(() => {
    const MAX_QUERIES = 8;
    const REPORT_NANOS = 250e6;
    // Gives up after this many queries without a usable sample, or when one stays pending too long
    const GIVE_UP_AFTER_QUERIES = 60;
    const QUERY_TIMEOUT_MILLIS = 2000;

    function create({gl, host}) {
        const t = {
            extension: gl.getExtension('EXT_disjoint_timer_query_webgl2'),
            queries: [],
            sumNanos: 0,
            samples: 0,
            reportedAt: 0,
            completedQueries: 0,
            hasSample: false,
            unavailable: false
        };

        function reportUnavailable() {
            if (t.unavailable) {
                return;
            }
            t.unavailable = true;
            for (const pending of t.queries) {
                gl.deleteQuery(pending.query);
            }
            t.queries.length = 0;
            host('gpuTime', -1, 0);
        }

        if (t.extension === null) {
            reportUnavailable();
        }

        // Returns null when this frame cannot be timed
        function begin() {
            if (t.extension === null || t.unavailable || t.queries.length >= MAX_QUERIES) {
                return null;
            }
            const query = gl.createQuery();
            if (query === null) {
                reportUnavailable();
                return null;
            }
            gl.beginQuery(t.extension.TIME_ELAPSED_EXT, query);
            return query;
        }

        function end(query) {
            if (query !== null) {
                gl.endQuery(t.extension.TIME_ELAPSED_EXT);
                t.queries.push({query, startedAt: performance.now()});
            }
        }

        function report() {
            if (t.extension === null || t.unavailable) {
                return;
            }
            while (t.queries.length > 0) {
                const pending = t.queries[0];
                if (!gl.getQueryParameter(pending.query, gl.QUERY_RESULT_AVAILABLE)) {
                    if (performance.now() - pending.startedAt >= QUERY_TIMEOUT_MILLIS) {
                        reportUnavailable();
                    }
                    break;
                }

                t.queries.shift();
                // a disjoint event (such as a clock change) makes the timing unreliable
                if (!gl.getParameter(t.extension.GPU_DISJOINT_EXT)) {
                    const nanos = gl.getQueryParameter(pending.query, gl.QUERY_RESULT);
                    if (Number.isFinite(nanos) && nanos >= 0) {
                        t.sumNanos += nanos;
                        t.samples++;
                        t.hasSample = true;
                    }
                }
                t.completedQueries++;
                gl.deleteQuery(pending.query);

                if (t.completedQueries >= GIVE_UP_AFTER_QUERIES && !t.hasSample) {
                    reportUnavailable();
                    return;
                }
            }

            const now = performance.now() * 1e6;
            if (t.samples > 0 && now - t.reportedAt >= REPORT_NANOS) {
                host('gpuTime', Math.round(t.sumNanos / t.samples / 1000), 0);
                t.sumNanos = 0;
                t.samples = 0;
                t.reportedAt = now;
            }
        }

        return Object.freeze({begin, end, report});
    }

    window.PhotonGpuTimer = Object.freeze({create});
})();
