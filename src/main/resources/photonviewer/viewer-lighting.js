'use strict';

// Evaluates the ground glow, fog and volumetric light on the GPU, on the same low-resolution grid SceneLighting.java
// uses. If the programs do not work here, Java sends CPU layers instead.
(() => {
    const {UNIT} = window.PhotonGl;
    const shaders = window.PhotonShaders;
    // bit of the features reported to Java (PageChannel.FEATURE_LIGHTING)
    const FEATURE = 1;
    // The lights texture has one light per row (4 texels); a fog takes 9 texels
    const LIGHT_ROWS = 128;
    const LIGHTING_BLOCK_FLOATS = 24;
    const FOG_TEXELS = 9;
    const FIRST_FOG_ROWS = 16;

    function create({gl, tools, buffers, maxTexture, layerSlot}) {
        const state = {
            ground: null, haze: null, groundTarget: null, hazeTarget: null, lights: null, fogs: null, fogRows: 0,
            block: null, uploaded: null, hazeDrawn: null
        };

        // Makes the programs and targets and tries a draw, so an incapable driver is found before the first lit frame
        function build() {
            state.ground = tools.program(shaders.ground);
            state.haze = tools.program(shaders.haze);
            state.lights = tools.floatTexture(4, LIGHT_ROWS);
            state.fogRows = FIRST_FOG_ROWS;
            state.fogs = tools.floatTexture(FOG_TEXELS, state.fogRows);
            state.groundTarget = gl.createFramebuffer();
            state.hazeTarget = gl.createFramebuffer();

            const cells = [tools.integerTexture(2, 2), tools.integerTexture(2, 2)];
            gl.getError();
            const trial = (p, framebuffer, count) => {
                gl.bindFramebuffer(gl.FRAMEBUFFER, framebuffer);
                const targets = [];
                for (let i = 0; i < count; i++) {
                    gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0 + i, gl.TEXTURE_2D, cells[i], 0);
                    targets.push(gl.COLOR_ATTACHMENT0 + i);
                }
                gl.drawBuffers(targets);
                if (gl.checkFramebufferStatus(gl.FRAMEBUFFER) !== gl.FRAMEBUFFER_COMPLETE) {
                    throw new Error('cells cannot be drawn to');
                }
                gl.viewport(0, 0, 2, 2);
                gl.useProgram(p.program);
                gl.uniform1i(p.uLights, UNIT.LIGHTS);
                gl.uniform1i(p.uFogs, UNIT.FOGS);
                tools.bind(UNIT.LIGHTS, state.lights);
                tools.bind(UNIT.FOGS, state.fogs);
                gl.uniform1i(p.uLightCount, 0);
                gl.uniform1i(p.uFogCount, 0);
                gl.uniform1f(p.uStep, 6);
                gl.uniform2f(p.uFrameSize, 12, 12);
                gl.bindVertexArray(buffers.emptyVao);
                gl.drawArrays(gl.TRIANGLES, 0, 3);
                if (gl.getError() !== gl.NO_ERROR) {
                    throw new Error('the lighting programs do not run');
                }
            };
            try {
                trial(state.ground, state.groundTarget, 1);
                trial(state.haze, state.hazeTarget, 2);
            } finally {
                gl.bindFramebuffer(gl.FRAMEBUFFER, null);
                cells.forEach(texture => gl.deleteTexture(texture));
            }
        }

        // Also cleans up after a build that stopped halfway
        function release() {
            for (const name of ['ground', 'haze']) {
                if (state[name] !== null) {
                    gl.deleteProgram(state[name].program);
                }
            }
            for (const name of ['groundTarget', 'hazeTarget']) {
                if (state[name] !== null) {
                    gl.deleteFramebuffer(state[name]);
                }
            }
            for (const name of ['lights', 'fogs']) {
                if (state[name] !== null) {
                    gl.deleteTexture(state[name]);
                }
            }
            Object.assign(state, {
                ground: null, haze: null, groundTarget: null, hazeTarget: null, lights: null,
                fogs: null, fogRows: 0, block: null, uploaded: null, hazeDrawn: null
            });
            gl.bindFramebuffer(gl.FRAMEBUFFER, null);
        }

        // Uploads the frame's lighting description, once per frame
        function upload(binary, frame) {
            if (state.uploaded === frame) {
                return;
            }
            const {o, nl, nf} = frame.lt;
            if (nl > LIGHT_ROWS) {
                throw new Error('a frame with ' + nl + ' lights');
            }
            const at = binary.byteOffset + o;
            state.block = new Float32Array(binary.buffer, at, LIGHTING_BLOCK_FLOATS);
            gl.pixelStorei(gl.UNPACK_ALIGNMENT, 4);
            if (nl > 0) {
                const lights = new Float32Array(binary.buffer, at + LIGHTING_BLOCK_FLOATS * 4, nl * 16);
                tools.bind(UNIT.SCRATCH, state.lights);
                gl.texSubImage2D(gl.TEXTURE_2D, 0, 0, 0, 4, nl, gl.RGBA, gl.FLOAT, lights);
            }
            if (nf > 0) {
                // the fog texture grows in powers of two
                if (nf > state.fogRows) {
                    let rows = state.fogRows;
                    while (rows < nf) {
                        rows *= 2;
                    }
                    if (rows > maxTexture) {
                        throw new Error('a frame with ' + nf + ' fogs');
                    }
                    gl.deleteTexture(state.fogs);
                    state.fogs = tools.floatTexture(FOG_TEXELS, rows);
                    state.fogRows = rows;
                }
                const fogs = new Float32Array(binary.buffer, at + (LIGHTING_BLOCK_FLOATS + nl * 16) * 4, nf * 36);
                tools.bind(UNIT.SCRATCH, state.fogs);
                gl.texSubImage2D(gl.TEXTURE_2D, 0, 0, 0, FOG_TEXELS, nf, gl.RGBA, gl.FLOAT, fogs);
            }
            state.uploaded = frame;
        }

        function setUniforms(p, op, frame) {
            const b = state.block;
            gl.uniform3f(p.uCamera, b[0], b[1], b[2]);
            gl.uniform3f(p.uForward, b[3], b[4], b[5]);
            gl.uniform3f(p.uRight, b[6], b[7], b[8]);
            gl.uniform3f(p.uUp, b[9], b[10], b[11]);
            gl.uniform1f(p.uFocal, b[12]);
            gl.uniform2f(p.uFrameSize, frame.w, frame.h);
            gl.uniform1f(p.uStep, op.s);
            gl.uniform1i(p.uLightCount, frame.lt.nl);
            gl.uniform1i(p.uFogCount, frame.lt.nf);
            tools.bind(UNIT.LIGHTS, state.lights);
            tools.bind(UNIT.FOGS, state.fogs);
            gl.uniform1i(p.uLights, UNIT.LIGHTS);
            gl.uniform1i(p.uFogs, UNIT.FOGS);
            if (p === state.ground) {
                const bg = frame.bg;
                gl.uniform1f(p.uAlbedo, b[13]);
                gl.uniform3f(p.uScene, ((bg >> 16) & 255) / 255, ((bg >> 8) & 255) / 255, (bg & 255) / 255);
            } else {
                gl.uniform1f(p.uFogScale, b[14]);
                gl.uniform1f(p.uVolumeScale, b[15]);
                gl.uniform1f(p.uForwardScattering, b[16]);
                gl.uniform1i(p.uFogSteps, b[17]);
                gl.uniform1i(p.uVolumePieces, b[18]);
            }
        }

        function drawCells(p, framebuffer, targets, op, frame) {
            const outside = gl.getParameter(gl.FRAMEBUFFER_BINDING);
            // unbind the layer textures, since they are about to be drawn to
            tools.bind(UNIT.LAYER, null);
            gl.bindFramebuffer(gl.FRAMEBUFFER, framebuffer);
            targets.forEach((texture, i) =>
                gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0 + i, gl.TEXTURE_2D, texture, 0));
            gl.drawBuffers(targets.map((texture, i) => gl.COLOR_ATTACHMENT0 + i));
            gl.viewport(0, 0, op.gw, op.gh);
            gl.disable(gl.BLEND);
            gl.colorMask(true, true, true, true);
            gl.useProgram(p.program);
            setUniforms(p, op, frame);
            gl.bindVertexArray(buffers.emptyVao);
            gl.drawArrays(gl.TRIANGLES, 0, 3);
            // back to the state the frame is drawn with
            gl.colorMask(true, true, true, false);
            gl.bindFramebuffer(gl.FRAMEBUFFER, outside);
            gl.viewport(0, 0, frame.w, frame.h);
        }

        // A layer op with src. One haze pass writes both transmittance and scattered light, so the first haze op draws
        // both.
        function evaluate(op, binary, frame) {
            if (state.ground === null) {
                throw new Error('the frame needs the lighting programs, which this page does not have');
            }
            upload(binary, frame);
            if (op.src === 'ground') {
                drawCells(state.ground, state.groundTarget, [layerSlot('add', op.gw, op.gh).texture], op, frame);
            } else if (state.hazeDrawn !== frame) {
                state.hazeDrawn = frame;
                const multiply = layerSlot('multiply', op.gw, op.gh);
                const screen = layerSlot('screen', op.gw, op.gh);
                drawCells(state.haze, state.hazeTarget, [multiply.texture, screen.texture], op, frame);
            }
        }

        return Object.freeze({build, release, evaluate});
    }

    window.PhotonLighting = Object.freeze({FEATURE, create});
})();
