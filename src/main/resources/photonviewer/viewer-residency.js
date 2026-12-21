'use strict';

// Keeps on the GPU what frames refer to: textures, fetched on first use, and tint tables, one per row of a single
// texture
(() => {
    const {UNIT} = window.PhotonGl;
    const MAX_TINTS = 1 << 13;
    const TINT_TEXELS = 256;
    const TINT_ROW_BYTES = TINT_TEXELS * 4;
    const TEXTURE_IDLE_FRAMES = 600;
    const TEXTURE_SWEEP_FRAMES = 300;

    function create({gl, tools, getBase, outOfDate, maxTexture}) {
        const tintTexture = tools.integerTexture(TINT_TEXELS, MAX_TINTS);
        // id of the tint table in each row (0: none); ids are doubles to match the JSON numbers
        const residentTints = new Float64Array(MAX_TINTS);
        const textures = new Map();

        async function resource(name) {
            const response = await fetch(getBase() + 'res/' + name, {cache: 'no-store'});
            // Java no longer has it: the frame is stale
            if (response.status === 404) {
                throw outOfDate;
            }
            if (!response.ok) {
                throw new Error('resource ' + name + ': HTTP ' + response.status);
            }
            return new Uint8Array(await response.arrayBuffer());
        }

        async function ensureTexture(id, width, height) {
            if (!textures.has(id)) {
                if (width > maxTexture || height > maxTexture) {
                    throw new Error('texture ' + width + 'x' + height + ' is larger than this GPU allows');
                }
                const bytes = await resource('tex/' + id);
                const entry = {texture: tools.integerTexture(width, height), used: 0};
                tools.upload(entry.texture, width, height, bytes);
                textures.set(id, entry);
            }
        }

        // Fetches the missing tables in one request and uploads consecutive rows together
        async function ensureTints(wanted) {
            const missing = [];
            for (const [slot, id] of wanted) {
                if (residentTints[slot] !== id) {
                    missing.push([slot, id]);
                }
            }
            if (missing.length === 0) {
                return;
            }
            const rows = await resource('tints/' + missing.map(([slot, id]) => slot + ':' + id).join(','));
            if (rows.length !== missing.length * TINT_ROW_BYTES) {
                throw new Error('tint rows: ' + rows.length + ' bytes for ' + missing.length + ' tints');
            }
            for (let from = 0; from < missing.length;) {
                let to = from + 1;
                while (to < missing.length && missing[to][0] === missing[to - 1][0] + 1) {
                    to++;
                }
                tools.upload(tintTexture, TINT_TEXELS, to - from,
                    rows.subarray(from * TINT_ROW_BYTES, to * TINT_ROW_BYTES), 0, missing[from][0]);
                from = to;
            }
            for (const [slot, id] of missing) {
                residentTints[slot] = id;
            }
        }

        // Resolves when everything the frame names is on the GPU
        function ensure(frame) {
            return Promise.all([ensureTints(frame.tints), ...frame.tex.map(([id, w, h]) => ensureTexture(id, w, h))]);
        }

        function use(id, seq) {
            const entry = id < 0 ? undefined : textures.get(id);
            if (entry === undefined) {
                return null;
            }
            entry.used = seq;
            return entry.texture;
        }

        // Drops idle textures; runs only when the frame number enters a new sweep period
        function sweep(seq, appliedSeq) {
            if (Math.floor(seq / TEXTURE_SWEEP_FRAMES) === Math.floor(appliedSeq / TEXTURE_SWEEP_FRAMES)) {
                return;
            }
            for (const [id, entry] of textures) {
                if (seq - entry.used > TEXTURE_IDLE_FRAMES) {
                    gl.deleteTexture(entry.texture);
                    textures.delete(id);
                }
            }
        }

        function bindTints() {
            tools.bind(UNIT.TINTS, tintTexture);
        }

        return Object.freeze({ensure, use, sweep, bindTints});
    }

    window.PhotonResidency = Object.freeze({MAX_TINTS, create});
})();
