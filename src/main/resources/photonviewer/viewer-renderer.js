'use strict';

// Draws the frames of GpuRasterizer.java with WebGL2: the backdrop, then the ops in order (triangle batches, light
// layers, portals), then the overlay vectors
(() => {
    const {UNIT} = window.PhotonGl;
    const shaders = window.PhotonShaders;
    const SOFTWARE_GL = /swiftshader|llvmpipe|softpipe|lavapipe|software|basic render/i;
    // bytes per instance, as written by GpuRasterizer.java and VectorPen.java
    const TRIANGLE_STRIDE = 64;
    const VECTOR_STRIDE = 48;

    function create({canvas, getBase, getApplied, setApplied, host, onFailure, outOfDate, frameProtocol}) {
        let gl = null;
        let tools = null;
        let programs = null;
        let buffers = null;
        let maxTexture = 0;
        let blendFactors = null;
        let blendEquations = null;
        let residency = null;
        let lighting = null;
        let portals = null;
        let gpuTimer = null;
        // one cell texture per blend mode of the light layers
        const layerTextures = {
            add: {texture: null, width: 0, height: 0},
            multiply: {texture: null, width: 0, height: 0},
            screen: {texture: null, width: 0, height: 0}
        };
        // per column and per row: the two cells to blend and the weight
        const axes = {texture: null, size: 0};

        // A null context with failIfMajorPerformanceCaveat means the browser would render in software
        function createContext() {
            const attributes = {
                alpha: false, antialias: false, depth: false, stencil: false, premultipliedAlpha: false,
                preserveDrawingBuffer: false, powerPreference: 'high-performance'
            };

            const context = canvas.getContext('webgl2', {...attributes, failIfMajorPerformanceCaveat: true});
            return {context, software: context === null};
        }

        function describe(context) {
            const debug = context.getExtension('WEBGL_debug_renderer_info');
            return debug ? context.getParameter(debug.UNMASKED_RENDERER_WEBGL) : context.getParameter(context.RENDERER);
        }

        // Returns {ok: false, reason} if the page cannot draw frames, else {ok: true, ...} with the optional features
        // (bits) and a note on the missing ones
        function init(allowSoftware) {
            let {context, software} = createContext();
            if (context === null) {
                context = canvas.getContext('webgl2', {alpha: false, antialias: false, depth: false});
            }
            if (context === null) {
                return {ok: false, reason: 'WebGL2 is not available'};
            }
            gl = context;
            const renderer = String(describe(gl));
            software = (software || SOFTWARE_GL.test(renderer)) && !allowSoftware;
            maxTexture = gl.getParameter(gl.MAX_TEXTURE_SIZE);
            const version = String(gl.getParameter(gl.VERSION));
            if (software) {
                return {
                    ok: false,
                    reason: 'WebGL is software rendered (' + renderer + ')',
                    renderer,
                    version,
                    maxTexture
                };
            }
            // the tint texture has one row per slot
            if (maxTexture < window.PhotonResidency.MAX_TINTS) {
                return {
                    ok: false,
                    reason: 'the largest texture of this GPU (' + maxTexture + ') is too small',
                    renderer,
                    version,
                    maxTexture
                };
            }

            blendFactors = {
                ZERO: gl.ZERO, ONE: gl.ONE, SRC_COLOR: gl.SRC_COLOR, ONE_MINUS_SRC_COLOR: gl.ONE_MINUS_SRC_COLOR,
                DST_COLOR: gl.DST_COLOR, ONE_MINUS_DST_COLOR: gl.ONE_MINUS_DST_COLOR, SRC_ALPHA: gl.SRC_ALPHA,
                ONE_MINUS_SRC_ALPHA: gl.ONE_MINUS_SRC_ALPHA
            };
            blendEquations = {
                ADD: gl.FUNC_ADD, SUBTRACT: gl.FUNC_SUBTRACT, REVERSE_SUBTRACT: gl.FUNC_REVERSE_SUBTRACT,
                MIN: gl.MIN, MAX: gl.MAX
            };

            tools = window.PhotonGl.create(gl);
            programs = {
                triangle: tools.program(shaders.triangle),
                layer: tools.program(shaders.layer),
                vectors: tools.program(shaders.vectors)
            };
            buffers = {
                instances: gl.createBuffer(),
                triangleVao: gl.createVertexArray(),
                vectorVao: gl.createVertexArray(),
                emptyVao: gl.createVertexArray()
            };
            gl.bindVertexArray(buffers.vectorVao);
            for (let i = 0; i < 4; i++) {
                gl.enableVertexAttribArray(i);
                gl.vertexAttribDivisor(i, 1);
            }
            gpuTimer = window.PhotonGpuTimer.create({gl, host});
            residency = window.PhotonResidency.create({gl, tools, getBase, outOfDate, maxTexture});
            portals = window.PhotonPortals.create({gl, tools, buffers});
            lighting = window.PhotonLighting.create({gl, tools, buffers, maxTexture, layerSlot});
            let features = 0;
            let note = '';
            try {
                lighting.build();
                features |= window.PhotonLighting.FEATURE;
            } catch (error) {
                lighting.release();
                note = 'lighting stays on the CPU (' + (error && error.message || error) + ')';
            }
            canvas.addEventListener('webglcontextlost', event => {
                event.preventDefault();
                onFailure('the WebGL context was lost');
            });
            return {ok: true, renderer, version, maxTexture, features, note};
        }

        function resize(width, height) {
            if (canvas.width !== width || canvas.height !== height) {
                canvas.width = width;
                canvas.height = height;
            }
            gl.viewport(0, 0, width, height);
        }

        function layerSlot(name, width, height) {
            const slot = layerTextures[name];
            if (slot.width !== width || slot.height !== height) {
                if (slot.texture !== null) {
                    gl.deleteTexture(slot.texture);
                }
                slot.texture = tools.integerTexture(width, height);
                slot.width = width;
                slot.height = height;
            }
            return slot;
        }

        function uploadAxes(op, binary, frame) {
            const size = Math.max(frame.w, frame.h);
            if (axes.size < size) {
                if (axes.texture !== null) {
                    gl.deleteTexture(axes.texture);
                }
                axes.texture = tools.integerTexture(size, 2, gl.RGBA16UI);
                axes.size = size;
            }
            const at = binary.byteOffset + op.a;
            const values = new Uint16Array(binary.buffer, at, (frame.w + frame.h) * 4);
            tools.bind(UNIT.SCRATCH, axes.texture);
            gl.texSubImage2D(gl.TEXTURE_2D, 0, 0, 0, frame.w, 1, gl.RGBA_INTEGER, gl.UNSIGNED_SHORT, values.subarray(0, frame.w * 4));
            gl.texSubImage2D(gl.TEXTURE_2D, 0, 0, 1, frame.h, 1, gl.RGBA_INTEGER, gl.UNSIGNED_SHORT, values.subarray(frame.w * 4));
        }

        function drawLayer(op, binary, frame) {
            const mode = op.m === 'add' || op.m === 'multiply' ? op.m : 'screen';
            const slot = layerSlot(mode, op.gw, op.gh);
            if (op.src === undefined) {
                tools.upload(slot.texture, op.gw, op.gh, new Uint8Array(binary.buffer, binary.byteOffset + op.o, op.gw * op.gh * 4));
            } else {
                lighting.evaluate(op, binary, frame);
            }
            uploadAxes(op, binary, frame);
            gl.enable(gl.BLEND);
            gl.blendEquation(gl.FUNC_ADD);

            if (mode === 'add') {
                gl.blendFunc(gl.ONE, gl.ONE);
            } else if (mode === 'multiply') {
                gl.blendFunc(gl.DST_COLOR, gl.ZERO);
            } else {
                gl.blendFunc(gl.ONE_MINUS_DST_COLOR, gl.ONE);
            }
            gl.useProgram(programs.layer.program);
            tools.bind(UNIT.LAYER, slot.texture);
            tools.bind(UNIT.AXES, axes.texture);
            gl.uniform1i(programs.layer.uLayer, UNIT.LAYER);
            gl.uniform1i(programs.layer.uAxes, UNIT.AXES);
            gl.uniform1i(programs.layer.uFrameHeight, frame.h);
            gl.bindVertexArray(buffers.emptyVao);
            gl.drawArrays(gl.TRIANGLES, 0, 3);
        }

        // blends[index] is [enabled, equation, source, destination] (Blends.java); -1 is premultiplied over
        function setBlend(blends, index) {
            if (index < 0) {
                gl.enable(gl.BLEND);
                gl.blendEquation(gl.FUNC_ADD);
                gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA);
                return;
            }
            const [enabled, equation, source, destination] = blends[index];
            if (!enabled) {
                gl.disable(gl.BLEND);
                return;
            }
            gl.enable(gl.BLEND);
            gl.blendEquation(blendEquations[equation]);
            gl.blendFunc(blendFactors[source], blendFactors[destination]);
        }

        function drawBatch(op, blends, frame) {
            const triangle = portals.program(programs.triangle);
            if (!portals.masking()) {
                setBlend(blends, op.bl);
            }
            gl.useProgram(triangle.program);
            gl.uniform2i(triangle.uSize, op.w, op.h);
            const texels = residency.use(op.t, frame.seq);
            if (texels !== null) {
                tools.bind(UNIT.TEXELS, texels);
            }
            gl.bindVertexArray(buffers.triangleVao);
            gl.bindBuffer(gl.ARRAY_BUFFER, buffers.instances);

            // the attributes point into the frame's data at the batch offset
            gl.vertexAttribPointer(0, 4, gl.FLOAT, false, TRIANGLE_STRIDE, op.o);
            gl.vertexAttribPointer(1, 4, gl.FLOAT, false, TRIANGLE_STRIDE, op.o + 16);
            gl.vertexAttribPointer(2, 4, gl.FLOAT, false, TRIANGLE_STRIDE, op.o + 32);
            gl.vertexAttribPointer(3, 2, gl.FLOAT, false, TRIANGLE_STRIDE, op.o + 48);
            gl.vertexAttribIPointer(4, 2, gl.UNSIGNED_INT, TRIANGLE_STRIDE, op.o + 56);
            gl.drawArraysInstanced(gl.TRIANGLES, 0, 3, op.n);
        }

        function prepareTriangles(frame, binary) {
            residency.bindTints();
            gl.useProgram(programs.triangle.program);
            gl.uniform1i(programs.triangle.uTexels, UNIT.TEXELS);
            gl.uniform1i(programs.triangle.uTints, UNIT.TINTS);
            gl.uniform2f(programs.triangle.uFrame, frame.w, frame.h);
            gl.uniform1i(programs.triangle.uFrameHeight, frame.h);
            gl.bindVertexArray(buffers.triangleVao);
            for (let i = 0; i < 5; i++) {
                gl.enableVertexAttribArray(i);
                gl.vertexAttribDivisor(i, 1);
            }
            gl.bindBuffer(gl.ARRAY_BUFFER, buffers.instances);
            // the whole binary part goes up once; batches and vectors use offsets into it
            gl.bufferData(gl.ARRAY_BUFFER, binary, gl.STREAM_DRAW);
        }

        function drawVectors(frame, section) {
            gl.enable(gl.BLEND);
            gl.blendEquation(gl.FUNC_ADD);
            gl.blendFunc(gl.SRC_ALPHA, gl.ONE_MINUS_SRC_ALPHA);
            gl.useProgram(programs.vectors.program);
            gl.uniform2f(programs.vectors.uFrame, frame.w, frame.h);
            gl.bindVertexArray(buffers.vectorVao);
            gl.bindBuffer(gl.ARRAY_BUFFER, buffers.instances);
            gl.vertexAttribPointer(0, 4, gl.FLOAT, false, VECTOR_STRIDE, section.o);
            gl.vertexAttribPointer(1, 4, gl.FLOAT, false, VECTOR_STRIDE, section.o + 16);
            gl.vertexAttribPointer(2, 1, gl.FLOAT, false, VECTOR_STRIDE, section.o + 32);
            gl.vertexAttribIPointer(3, 2, gl.UNSIGNED_INT, VECTOR_STRIDE, section.o + 36);
            gl.drawArraysInstanced(gl.TRIANGLE_STRIP, 0, 4, section.n);
            gl.disable(gl.BLEND);
        }

        function drawBackdrop(frame) {
            const color = frame.bg;
            gl.clearColor(((color >> 16) & 255) / 255, ((color >> 8) & 255) / 255, (color & 255) / 255, 1);
            gl.clear(gl.COLOR_BUFFER_BIT);
            if (frame.vb) {
                drawVectors(frame, frame.vb);
            }
        }

        function drawFrame(frame, binary) {
            resize(frame.w, frame.h);
            gl.disable(gl.SCISSOR_TEST);
            gl.colorMask(true, true, true, true);
            gl.disable(gl.BLEND);
            prepareTriangles(frame, binary);
            drawBackdrop(frame);
            // alpha writes stay off while the frame is drawn
            gl.colorMask(true, true, true, false);
            gl.blendColor(0, 0, 0, 0);

            portals.reset();
            try {
                for (const op of frame.ops) {
                    if (op.k === 'b') {
                        if (!portals.skipping()) {
                            drawBatch(op, frame.blends, frame);
                        }
                    } else if (op.k === 'p') {
                        portals.op(op, frame);
                    } else {
                        drawLayer(op, binary, frame);
                    }
                }
            } finally {
                portals.finish();
            }
            if (frame.vo) {
                drawVectors(frame, frame.vo);
            }
            gl.colorMask(true, true, true, true);
        }

        async function draw(buffer) {
            const {frame, binary} = frameProtocol.parse(buffer);
            if (frame.w > maxTexture || frame.h > maxTexture) {
                throw new Error('a ' + frame.w + 'x' + frame.h + ' viewer is larger than this GPU allows');
            }

            await residency.ensure(frame);

            const gpuQuery = gpuTimer.begin();
            drawFrame(frame, binary);
            gpuTimer.end(gpuQuery);

            // sweep compares with the previous frame number, so it runs before setApplied
            residency.sweep(frame.seq, getApplied());
            setApplied(frame.seq);
        }

        function reportGpuTime() {
            if (gpuTimer !== null) {
                gpuTimer.report();
            }
        }

        return {init, draw, reportGpuTime};
    }

    window.PhotonViewerRenderer = Object.freeze({create});
})();
