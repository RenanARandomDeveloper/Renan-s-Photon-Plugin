'use strict';

(() => {
    function create({canvas, getBase, getApplied, setApplied, host, onFailure, outOfDate, frameProtocol}) {
        const MAX_TINTS = 1 << 13;
        const SOFTWARE_GL = /swiftshader|llvmpipe|softpipe|lavapipe|software|basic render/i;
        const SCRATCH_UNIT = 7;
        const TEXTURE_IDLE_FRAMES = 600;
        const TEXTURE_SWEEP_FRAMES = 300;
        const MAX_GPU_QUERIES = 8;
        const GPU_REPORT_NANOS = 250e6;

        const BLEND_FACTORS = {};
        const BLEND_EQUATIONS = {};

        let gl = null;
        let programs = null;
        let buffers = null;
        let maxTexture = 0;
        let tintTexture = null;
        const layerTextures = {add: null, multiply: null, screen: null};
        const portal = {
            broken: false, programs: null, coverage: null, planes: new Map(), width: 0, height: 0,
            mask: null, active: null
        };
        const axes = {texture: null, size: 0};
        const textures = new Map();

        const gpuTimer = {
            extension: null,
            queries: [],
            sumNanos: 0,
            samples: 0,
            reportedAt: 0,
            completedQueries: 0,
            hasSample: false,
            unavailable: false
        };

        const FULLSCREEN = `#version 300 es
void main() {
    gl_Position = vec4(float((gl_VertexID << 1) & 2) * 2.0 - 1.0, float(gl_VertexID & 2) * 2.0 - 1.0, 0.0, 1.0);
}`;

        const PRECISION = `precision highp float;
precision highp int;
precision highp usampler2D;
`;

        const PIXEL = `ivec2 pixel(int frameHeight) { return ivec2(int(gl_FragCoord.x), frameHeight - 1 - int(gl_FragCoord.y)); }
`;

        const TRIANGLE_VERTEX = `#version 300 es
${PRECISION}
layout(location = 0) in vec4 aEdge;
layout(location = 1) in vec4 aCorner;
layout(location = 2) in vec4 aSource;
layout(location = 3) in vec2 aSourceY;
layout(location = 4) in uvec2 aTint;
uniform vec2 uFrame;
flat out vec2 vOrigin;
flat out vec4 vSource;
flat out vec2 vSourceY;
flat out uvec2 vTint;
void main() {
    vec2 p = gl_VertexID == 0 ? aEdge.xy : (gl_VertexID == 1 ? aEdge.zw : aCorner.xy);
    gl_Position = vec4(p.x / uFrame.x * 2.0 - 1.0, 1.0 - p.y / uFrame.y * 2.0, 0.0, 1.0);
    vOrigin = aCorner.zw;
    vSource = aSource;
    vSourceY = aSourceY;
    vTint = aTint;
}`;

        const TRIANGLE_FRAGMENT = `#version 300 es
${PRECISION}
${PIXEL}
uniform usampler2D uTexels;
uniform usampler2D uTints;
uniform ivec2 uSize;
uniform int uFrameHeight;
flat in vec2 vOrigin;
flat in vec4 vSource;
flat in vec2 vSourceY;
flat in uvec2 vTint;
out vec4 outColor;

const uint BILINEAR = 1u;
const uint STRAIGHT = 2u;
const uint SOLID = 4u;

uint mul8(uint a, uint b) {
    return (a * b * 65793u + 8388608u) >> 24;
}

uvec4 premultiply(uvec4 c) {
    if (c.a == 0u) {
        return uvec4(0u);
    }
    if (c.a == 255u) {
        return c;
    }
    return uvec4(mul8(c.a, c.r), mul8(c.a, c.g), mul8(c.a, c.b), c.a);
}

uvec4 tinted(ivec2 at) {
    if ((vTint.y & SOLID) != 0u) {
        uint c = vTint.x;
        return uvec4((c >> 16) & 255u, (c >> 8) & 255u, c & 255u, c >> 24);
    }
    uvec4 s = texelFetch(uTexels, at, 0);
    if (s.a < (vTint.x >> 16)) {
        return uvec4(0u);
    }
    int row = int(vTint.x & 65535u);
    return uvec4(texelFetch(uTints, ivec2(int(s.b), row), 0).r, texelFetch(uTints, ivec2(int(s.g), row), 0).g,
        texelFetch(uTints, ivec2(int(s.r), row), 0).b, texelFetch(uTints, ivec2(int(s.a), row), 0).a);
}

uvec4 bilinear(vec2 s) {
    vec2 q = s - 0.5;
    vec2 f = floor(q);
    ivec2 w = ivec2(f);
    int xf = min(int(floor((q.x - f.x) * 256.0)), 255);
    int yf = min(int(floor((q.y - f.y) * 256.0)), 255);
    int x0 = w.x < 0 ? 0 : w.x;
    int x1 = (w.x < 0 || w.x + 1 >= uSize.x) ? x0 : w.x + 1;
    int y0 = w.y < 0 ? 0 : w.y;
    int y1 = (w.y < 0 || w.y + 1 >= uSize.y) ? y0 : w.y + 1;
    ivec4 c00 = ivec4(premultiply(tinted(ivec2(x0, y0))));
    ivec4 c01 = ivec4(premultiply(tinted(ivec2(x1, y0))));
    ivec4 c10 = ivec4(premultiply(tinted(ivec2(x0, y1))));
    ivec4 c11 = ivec4(premultiply(tinted(ivec2(x1, y1))));
    ivec4 top = (c00 << 8) + (c01 - c00) * xf;
    ivec4 bottom = (c10 << 8) + (c11 - c10) * xf;
    ivec4 v = (top << 8) + (bottom - top) * yf;
    return uvec4(((v + 32768) >> 16) & 255);
}

void main() {
    vec2 d = vec2(pixel(uFrameHeight)) - vOrigin;
    vec2 s = vec2(vSource.x + d.x * vSource.z + d.y * vSource.w, vSource.y + d.x * vSourceY.x + d.y * vSourceY.y);
    if (s.x < 0.0 || s.y < 0.0 || s.x >= float(uSize.x) || s.y >= float(uSize.y)) {
        discard;
    }
    uvec4 c;
    if ((vTint.y & BILINEAR) != 0u) {
        c = bilinear(s);
    } else {
        c = tinted(min(ivec2(floor(s)), uSize - 1));
        if ((vTint.y & STRAIGHT) == 0u) {
            c = premultiply(c);
        }
    }
    outColor = vec4(c) / 255.0;
}`;

        const LAYER_FRAGMENT = `#version 300 es
${PRECISION}
${PIXEL}
uniform usampler2D uLayer;
uniform usampler2D uAxes;
uniform int uFrameHeight;
out vec4 outColor;

uvec3 texel(uint x, uint y) {
    return texelFetch(uLayer, ivec2(x, y), 0).bgr;
}

void main() {
    ivec2 p = pixel(uFrameHeight);
    uvec3 ax = texelFetch(uAxes, ivec2(p.x, 0), 0).rgb;
    uvec3 ay = texelFetch(uAxes, ivec2(p.y, 1), 0).rgb;
    int xf = int(ax.z);
    int yf = int(ay.z);
    ivec3 c00 = ivec3(texel(ax.x, ay.x)), c01 = ivec3(texel(ax.y, ay.x));
    ivec3 c10 = ivec3(texel(ax.x, ay.y)), c11 = ivec3(texel(ax.y, ay.y));
    ivec3 top = (c00 << 8) + (c01 - c00) * xf;
    ivec3 bottom = (c10 << 8) + (c11 - c10) * xf;
    ivec3 v = (top << 8) + (bottom - top) * yf;
    outColor = vec4(vec3(((v + 32768) >> 16) & 255) / 255.0, 1.0);
}`;

        const RUN_VERTEX = `#version 300 es
${PRECISION}
layout(location = 0) in uvec3 aRun;
uniform vec2 uFrame;
uniform bool uOpaque;
flat out vec4 vColor;
void main() {
    float x = float(aRun.x & 65535u);
    float y = float(aRun.x >> 16);
    vec2 corner = vec2(float(gl_VertexID & 1), float(gl_VertexID >> 1));
    vec2 p = vec2(x + corner.x * float(aRun.y), y + corner.y);
    gl_Position = vec4(p.x / uFrame.x * 2.0 - 1.0, 1.0 - p.y / uFrame.y * 2.0, 0.0, 1.0);
    uint c = aRun.z;
    vColor = vec4(float((c >> 16) & 255u), float((c >> 8) & 255u), float(c & 255u), uOpaque ? 255.0 : float(c >> 24)) / 255.0;
}`;

        const RUN_FRAGMENT = `#version 300 es
${PRECISION}
flat in vec4 vColor;
out vec4 outColor;
void main() {
    outColor = vColor;
}`;

        function derive(source, edits) {
            let out = source;
            for (const [from, to] of edits) {
                if (out.split(from).length !== 2) {
                    throw new Error('portal shader: anchor not found');
                }
                out = out.replace(from, () => to);
            }
            return out;
        }

        const PORTAL_PLANE_FRAGMENT = `#version 300 es
${PRECISION}
precision highp sampler2D;
uniform sampler2D uCoverage;
uniform float uCutoff;
out vec4 outColor;
void main() {
    if (texelFetch(uCoverage, ivec2(gl_FragCoord.xy), 0).r <= uCutoff) {
        discard;
    }
    outColor = vec4(1.0);
}`;

        function compile(type, source) {
            const shader = gl.createShader(type);
            gl.shaderSource(shader, source);
            gl.compileShader(shader);
            if (!gl.getShaderParameter(shader, gl.COMPILE_STATUS)) {
                throw new Error('shader: ' + gl.getShaderInfoLog(shader));
            }
            return shader;
        }

        function program(vertex, fragment, uniforms) {
            const p = gl.createProgram();
            gl.attachShader(p, compile(gl.VERTEX_SHADER, vertex));
            gl.attachShader(p, compile(gl.FRAGMENT_SHADER, fragment));
            gl.linkProgram(p);
            if (!gl.getProgramParameter(p, gl.LINK_STATUS)) {
                throw new Error('program: ' + gl.getProgramInfoLog(p));
            }
            const locations = {program: p};
            for (const name of uniforms) {
                locations[name] = gl.getUniformLocation(p, name);
            }
            return locations;
        }

        function integerTexture(width, height, format = gl.RGBA8UI) {
            const t = gl.createTexture();
            gl.activeTexture(gl.TEXTURE0 + SCRATCH_UNIT);
            gl.bindTexture(gl.TEXTURE_2D, t);
            gl.texStorage2D(gl.TEXTURE_2D, 1, format, width, height);

            gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.NEAREST);
            gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.NEAREST);
            return t;
        }

        function upload(texture, width, height, bytes) {
            gl.activeTexture(gl.TEXTURE0 + SCRATCH_UNIT);
            gl.bindTexture(gl.TEXTURE_2D, texture);
            gl.pixelStorei(gl.UNPACK_ALIGNMENT, 4);
            gl.texSubImage2D(gl.TEXTURE_2D, 0, 0, 0, width, height, gl.RGBA_INTEGER, gl.UNSIGNED_BYTE, bytes);
        }

        function bind(unit, texture) {
            gl.activeTexture(gl.TEXTURE0 + unit);
            gl.bindTexture(gl.TEXTURE_2D, texture);
        }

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
            if (maxTexture < MAX_TINTS) {
                return {
                    ok: false,
                    reason: 'the largest texture of this GPU (' + maxTexture + ') is too small',
                    renderer,
                    version,
                    maxTexture
                };
            }

            Object.assign(BLEND_FACTORS, {
                ZERO: gl.ZERO, ONE: gl.ONE, SRC_COLOR: gl.SRC_COLOR, ONE_MINUS_SRC_COLOR: gl.ONE_MINUS_SRC_COLOR,
                DST_COLOR: gl.DST_COLOR, ONE_MINUS_DST_COLOR: gl.ONE_MINUS_DST_COLOR, SRC_ALPHA: gl.SRC_ALPHA,
                ONE_MINUS_SRC_ALPHA: gl.ONE_MINUS_SRC_ALPHA
            });
            Object.assign(BLEND_EQUATIONS, {
                ADD: gl.FUNC_ADD, SUBTRACT: gl.FUNC_SUBTRACT, REVERSE_SUBTRACT: gl.FUNC_REVERSE_SUBTRACT,
                MIN: gl.MIN, MAX: gl.MAX
            });

            programs = {
                triangle: program(TRIANGLE_VERTEX, TRIANGLE_FRAGMENT,
                    ['uFrame', 'uTexels', 'uTints', 'uSize', 'uFrameHeight']),
                layer: program(FULLSCREEN, LAYER_FRAGMENT, ['uLayer', 'uAxes', 'uFrameHeight']),
                runs: program(RUN_VERTEX, RUN_FRAGMENT, ['uFrame', 'uOpaque'])
            };
            buffers = {
                instances: gl.createBuffer(),
                triangleVao: gl.createVertexArray(),
                runVao: gl.createVertexArray(),
                emptyVao: gl.createVertexArray()
            };
            gl.bindVertexArray(buffers.runVao);
            gl.enableVertexAttribArray(0);
            gl.vertexAttribDivisor(0, 1);
            gpuTimer.extension = gl.getExtension('EXT_disjoint_timer_query_webgl2');
            if (gpuTimer.extension === null) {
                reportGpuUnavailable();
            }
            tintTexture = integerTexture(256, MAX_TINTS);
            for (const name of Object.keys(layerTextures)) {
                layerTextures[name] = {texture: null, width: 0, height: 0};
            }
            canvas.addEventListener('webglcontextlost', event => {
                event.preventDefault();
                onFailure('the WebGL context was lost');
            });
            return {ok: true, renderer, version, maxTexture};
        }

        async function resource(name) {
            const response = await fetch(getBase() + 'res/' + name, {cache: 'no-store'});
            if (response.status === 404) {
                throw outOfDate;
            }
            if (!response.ok) {
                throw new Error('resource ' + name + ': HTTP ' + response.status);
            }
            return new Uint8Array(await response.arrayBuffer());
        }

        async function ensureTexture(id, width, height) {
            let known = textures.get(id);
            if (!known) {
                if (width > maxTexture || height > maxTexture) {
                    throw new Error('texture ' + width + 'x' + height + ' is larger than this GPU allows');
                }
                const bytes = await resource('tex/' + id);
                known = {texture: integerTexture(width, height), used: 0};
                upload(known.texture, width, height, bytes);
                textures.set(id, known);
            }
            return known;
        }

        function forgetOldTextures(seq) {
            for (const [id, entry] of textures) {
                if (seq - entry.used > TEXTURE_IDLE_FRAMES) {
                    gl.deleteTexture(entry.texture);
                    textures.delete(id);
                }
            }
        }

        function resize(width, height) {
            if (canvas.width !== width || canvas.height !== height) {
                canvas.width = width;
                canvas.height = height;
            }
            gl.viewport(0, 0, width, height);
        }

        function uploadAxes(op, binary, frame) {
            const size = Math.max(frame.w, frame.h);
            if (axes.size < size) {
                if (axes.texture !== null) {
                    gl.deleteTexture(axes.texture);
                }
                axes.texture = integerTexture(size, 2, gl.RGBA16UI);
                axes.size = size;
            }
            const at = binary.byteOffset + op.o + op.gw * op.gh * 4;
            const values = new Uint16Array(binary.buffer, at, (frame.w + frame.h) * 4);
            gl.activeTexture(gl.TEXTURE0 + SCRATCH_UNIT);
            gl.bindTexture(gl.TEXTURE_2D, axes.texture);
            gl.texSubImage2D(gl.TEXTURE_2D, 0, 0, 0, frame.w, 1, gl.RGBA_INTEGER, gl.UNSIGNED_SHORT, values.subarray(0, frame.w * 4));
            gl.texSubImage2D(gl.TEXTURE_2D, 0, 0, 1, frame.h, 1, gl.RGBA_INTEGER, gl.UNSIGNED_SHORT, values.subarray(frame.w * 4));
        }

        function drawLayer(op, binary, frame) {
            const slot = layerTextures[op.m === 'add' ? 'add' : op.m === 'multiply' ? 'multiply' : 'screen'];
            if (slot.width !== op.gw || slot.height !== op.gh) {
                if (slot.texture !== null) {
                    gl.deleteTexture(slot.texture);
                }
                slot.texture = integerTexture(op.gw, op.gh);
                slot.width = op.gw;
                slot.height = op.gh;
            }
            upload(slot.texture, op.gw, op.gh, new Uint8Array(binary.buffer, binary.byteOffset + op.o, op.gw * op.gh * 4));
            uploadAxes(op, binary, frame);
            gl.enable(gl.BLEND);
            gl.blendEquation(gl.FUNC_ADD);

            if (op.m === 'add') {
                gl.blendFunc(gl.ONE, gl.ONE);
            } else if (op.m === 'multiply') {
                gl.blendFunc(gl.DST_COLOR, gl.ZERO);
            } else {
                gl.blendFunc(gl.ONE_MINUS_DST_COLOR, gl.ONE);
            }
            gl.useProgram(programs.layer.program);
            bind(2, slot.texture);
            bind(3, axes.texture);
            gl.uniform1i(programs.layer.uLayer, 2);
            gl.uniform1i(programs.layer.uAxes, 3);
            gl.uniform1i(programs.layer.uFrameHeight, frame.h);
            gl.bindVertexArray(buffers.emptyVao);
            gl.drawArrays(gl.TRIANGLES, 0, 3);
        }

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
            gl.blendEquation(BLEND_EQUATIONS[equation]);
            gl.blendFunc(BLEND_FACTORS[source], BLEND_FACTORS[destination]);
        }

        function drawBatch(op, blends, frame) {
            const entry = op.t < 0 ? null : textures.get(op.t);
            const triangle = portal.active || programs.triangle;
            if (portal.mask === null) {
                setBlend(blends, op.bl);
            }
            gl.useProgram(triangle.program);
            gl.uniform2i(triangle.uSize, op.w, op.h);
            if (entry) {
                bind(0, entry.texture);
                entry.used = frame.seq;
            }
            gl.bindVertexArray(buffers.triangleVao);
            gl.bindBuffer(gl.ARRAY_BUFFER, buffers.instances);

            gl.vertexAttribPointer(0, 4, gl.FLOAT, false, 64, op.o);
            gl.vertexAttribPointer(1, 4, gl.FLOAT, false, 64, op.o + 16);
            gl.vertexAttribPointer(2, 4, gl.FLOAT, false, 64, op.o + 32);
            gl.vertexAttribPointer(3, 2, gl.FLOAT, false, 64, op.o + 48);
            gl.vertexAttribIPointer(4, 2, gl.UNSIGNED_INT, 64, op.o + 56);
            gl.drawArraysInstanced(gl.TRIANGLES, 0, 3, op.n);
        }

        function prepareTriangles(frame, tints, binary) {
            if (frame.tints > 0) {
                upload(tintTexture, 256, frame.tints, tints);
            }
            bind(1, tintTexture);
            gl.useProgram(programs.triangle.program);
            gl.uniform1i(programs.triangle.uTexels, 0);
            gl.uniform1i(programs.triangle.uTints, 1);
            gl.uniform2f(programs.triangle.uFrame, frame.w, frame.h);
            gl.uniform1i(programs.triangle.uFrameHeight, frame.h);
            gl.bindVertexArray(buffers.triangleVao);
            for (let i = 0; i < 5; i++) {
                gl.enableVertexAttribArray(i);
                gl.vertexAttribDivisor(i, 1);
            }
            gl.bindBuffer(gl.ARRAY_BUFFER, buffers.instances);
            gl.bufferData(gl.ARRAY_BUFFER, binary, gl.STREAM_DRAW);
        }

        function drawRuns(frame, runs, opaque) {
            gl.useProgram(programs.runs.program);
            gl.uniform2f(programs.runs.uFrame, frame.w, frame.h);
            gl.uniform1i(programs.runs.uOpaque, opaque ? 1 : 0);
            gl.bindVertexArray(buffers.runVao);
            gl.bindBuffer(gl.ARRAY_BUFFER, buffers.instances);
            gl.vertexAttribIPointer(0, 3, gl.UNSIGNED_INT, 12, runs.o);
            gl.drawArraysInstanced(gl.TRIANGLE_STRIP, 0, 4, runs.n);
        }

        function drawBackdrop(frame) {
            const color = frame.bd.c;
            gl.clearColor(((color >> 16) & 255) / 255, ((color >> 8) & 255) / 255, (color & 255) / 255, 1);
            gl.clear(gl.COLOR_BUFFER_BIT);
            if (frame.bd.n > 0) {
                drawRuns(frame, frame.bd, true);
            }
        }

        function drawOverlay(frame) {
            gl.enable(gl.BLEND);
            gl.blendEquation(gl.FUNC_ADD);
            gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA);
            drawRuns(frame, frame.ov, false);
        }

        function portalTarget(width, height) {
            const texture = gl.createTexture();
            bind(SCRATCH_UNIT, texture);
            gl.texStorage2D(gl.TEXTURE_2D, 1, gl.RGBA8, width, height);
            gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.NEAREST);
            gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.NEAREST);
            gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
            gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
            const fbo = gl.createFramebuffer();
            gl.bindFramebuffer(gl.FRAMEBUFFER, fbo);
            gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0, gl.TEXTURE_2D, texture, 0);
            const status = gl.checkFramebufferStatus(gl.FRAMEBUFFER);
            gl.bindFramebuffer(gl.FRAMEBUFFER, null);
            if (status !== gl.FRAMEBUFFER_COMPLETE) {
                gl.deleteFramebuffer(fbo);
                gl.deleteTexture(texture);
                throw new Error('portal target is incomplete (' + status + ')');
            }
            return {texture, fbo, seq: -1};
        }

        function releasePortalTargets() {
            for (const target of [portal.coverage, ...portal.planes.values()]) {
                if (target) {
                    gl.deleteFramebuffer(target.fbo);
                    gl.deleteTexture(target.texture);
                }
            }
            portal.planes.clear();
            portal.coverage = null;
        }

        function failPortals(error) {
            portal.broken = true;
            portal.mask = portal.mask === null ? null : {skip: true};
            portal.active = null;
            gl.bindFramebuffer(gl.FRAMEBUFFER, null);
            console.warn('stencil portals are not available on this GPU: ' + error);
        }

        function preparePortals(frame) {
            if (portal.broken) {
                return false;
            }
            try {
                if (portal.programs === null) {
                    const uniforms = ['uFrame', 'uTexels', 'uTints', 'uSize', 'uFrameHeight'];
                    portal.programs = {
                        mask: program(TRIANGLE_VERTEX, derive(TRIANGLE_FRAGMENT, [
                            ['outColor = vec4(c) / 255.0;', 'outColor = vec4(float(c.a) / 255.0);']
                        ]), uniforms),
                        content: program(TRIANGLE_VERTEX, derive(TRIANGLE_FRAGMENT, [
                            ['uniform int uFrameHeight;',
                                'uniform int uFrameHeight;\nprecision highp sampler2D;\nuniform sampler2D uPortal;\nuniform float uInside;'],
                            ['void main() {',
                                'void main() {\n    if ((texelFetch(uPortal, ivec2(gl_FragCoord.xy), 0).r > 0.5) != (uInside > 0.5)) {\n        discard;\n    }']
                        ]), uniforms.concat(['uPortal', 'uInside'])),
                        plane: program(FULLSCREEN, PORTAL_PLANE_FRAGMENT, ['uCoverage', 'uCutoff'])
                    };
                }
                if (portal.coverage === null || portal.width !== frame.w || portal.height !== frame.h) {
                    releasePortalTargets();
                    portal.coverage = portalTarget(frame.w, frame.h);
                    portal.width = frame.w;
                    portal.height = frame.h;
                }
                return true;
            } catch (error) {
                failPortals(error);
                return false;
            }
        }

        function portalPlane(id, frame) {
            let plane = portal.planes.get(id);
            if (plane === undefined) {
                plane = portalTarget(frame.w, frame.h);
                portal.planes.set(id, plane);
            }
            if (plane.seq !== frame.seq) {
                gl.bindFramebuffer(gl.FRAMEBUFFER, plane.fbo);
                gl.colorMask(true, true, true, true);
                gl.clearColor(0, 0, 0, 0);
                gl.clear(gl.COLOR_BUFFER_BIT);
                gl.bindFramebuffer(gl.FRAMEBUFFER, null);
                gl.colorMask(true, true, true, false);
                plane.seq = frame.seq;
            }
            return plane;
        }

        function useTriangleProgram(p, frame) {
            gl.useProgram(p.program);
            gl.uniform1i(p.uTexels, 0);
            gl.uniform1i(p.uTints, 1);
            gl.uniform2f(p.uFrame, frame.w, frame.h);
            gl.uniform1i(p.uFrameHeight, frame.h);
        }

        function endPortalMask(frame) {
            const mask = portal.mask;
            portal.mask = null;
            portal.active = null;
            if (mask === null || mask.skip) {
                return;
            }
            try {
                const plane = portalPlane(mask.id, frame);
                const p = portal.programs.plane;
                gl.bindFramebuffer(gl.FRAMEBUFFER, plane.fbo);
                gl.disable(gl.BLEND);
                gl.useProgram(p.program);
                bind(5, portal.coverage.texture);
                gl.uniform1i(p.uCoverage, 5);
                gl.uniform1f(p.uCutoff, mask.cutoff);
                gl.bindVertexArray(buffers.emptyVao);
                gl.drawArrays(gl.TRIANGLES, 0, 3);
            } catch (error) {
                failPortals(error);
            } finally {
                gl.bindFramebuffer(gl.FRAMEBUFFER, null);
                bind(5, null);
                gl.colorMask(true, true, true, false);
            }
        }

        function drawPortalOp(op, frame) {
            if (op.a === 'mask') {
                portal.mask = {skip: true};
                if (!preparePortals(frame)) {
                    return;
                }
                try {
                    bind(5, null);
                    gl.bindFramebuffer(gl.FRAMEBUFFER, portal.coverage.fbo);
                    gl.colorMask(true, true, true, true);
                    gl.disable(gl.BLEND);
                    gl.clearColor(0, 0, 0, 0);
                    gl.clear(gl.COLOR_BUFFER_BIT);
                    gl.enable(gl.BLEND);
                    gl.blendEquation(gl.MAX);
                    gl.blendFunc(gl.ONE, gl.ONE);
                    portal.mask = {skip: false, id: op.id, cutoff: op.c};
                    portal.active = portal.programs.mask;
                    useTriangleProgram(portal.active, frame);
                } catch (error) {
                    failPortals(error);
                }
            } else if (op.a === 'in' || op.a === 'out') {
                portal.active = null;
                if (portal.broken || portal.coverage === null) {
                    return;
                }
                try {
                    const plane = portalPlane(op.id, frame);
                    const p = portal.programs.content;
                    useTriangleProgram(p, frame);
                    bind(4, plane.texture);
                    gl.uniform1i(p.uPortal, 4);
                    gl.uniform1f(p.uInside, op.a === 'in' ? 1 : 0);
                    portal.active = p;
                } catch (error) {
                    failPortals(error);
                }
            } else if (portal.mask !== null) {
                endPortalMask(frame);
            } else {
                portal.active = null;
            }
        }

        function drawFrame(frame, tints, binary) {
            resize(frame.w, frame.h);
            gl.disable(gl.SCISSOR_TEST);
            gl.colorMask(true, true, true, true);
            gl.disable(gl.BLEND);
            prepareTriangles(frame, tints, binary);
            drawBackdrop(frame);
            gl.colorMask(true, true, true, false);
            gl.blendColor(0, 0, 0, 0);

            portal.mask = null;
            portal.active = null;
            try {
                for (const op of frame.ops) {
                    if (op.k === 'b') {
                        if (portal.mask === null || !portal.mask.skip) {
                            drawBatch(op, frame.blends, frame);
                        }
                    } else if (op.k === 'p') {
                        drawPortalOp(op, frame);
                    } else {
                        drawLayer(op, binary, frame);
                    }
                }
            } finally {
                portal.mask = null;
                portal.active = null;
                gl.bindFramebuffer(gl.FRAMEBUFFER, null);
            }
            if (frame.ov) {
                drawOverlay(frame);
            }
            gl.colorMask(true, true, true, true);
        }

        async function draw(buffer) {
            const {frame, tints, binary} = frameProtocol.parse(buffer);
            if (frame.w > maxTexture || frame.h > maxTexture) {
                throw new Error('a ' + frame.w + 'x' + frame.h + ' viewer is larger than this GPU allows');
            }

            await Promise.all(frame.tex.map(([id, w, h]) => ensureTexture(id, w, h)));

            const gpuQuery = beginGpuTimer();
            drawFrame(frame, tints, binary);
            endGpuTimer(gpuQuery);

            if (Math.floor(frame.seq / TEXTURE_SWEEP_FRAMES) !== Math.floor(getApplied() / TEXTURE_SWEEP_FRAMES)) {
                forgetOldTextures(frame.seq);
            }
            setApplied(frame.seq);
        }

        function beginGpuTimer() {
            const t = gpuTimer;
            if (t.extension === null || t.unavailable || t.queries.length >= MAX_GPU_QUERIES) {
                return null;
            }
            const query = gl.createQuery();
            if (query === null) {
                reportGpuUnavailable();
                return null;
            }
            gl.beginQuery(t.extension.TIME_ELAPSED_EXT, query);
            return query;
        }

        function endGpuTimer(query) {
            if (query !== null) {
                gl.endQuery(gpuTimer.extension.TIME_ELAPSED_EXT);
                gpuTimer.queries.push({query, startedAt: performance.now()});
            }
        }

        function reportGpuUnavailable() {
            const t = gpuTimer;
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

        function reportGpuTime() {
            const t = gpuTimer;
            if (t.extension === null || t.unavailable) {
                return;
            }
            while (t.queries.length > 0) {
                const pending = t.queries[0];
                if (!gl.getQueryParameter(pending.query, gl.QUERY_RESULT_AVAILABLE)) {
                    if (performance.now() - pending.startedAt >= 2000) {
                        reportGpuUnavailable();
                    }
                    break;
                }

                t.queries.shift();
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

                if (t.completedQueries >= 60 && !t.hasSample) {
                    reportGpuUnavailable();
                    return;
                }
            }

            const now = performance.now() * 1e6;
            if (t.samples > 0 && now - t.reportedAt >= GPU_REPORT_NANOS) {
                host('gpuTime', Math.round(t.sumNanos / t.samples / 1000), 0);
                t.sumNanos = 0;
                t.samples = 0;
                t.reportedAt = now;
            }
        }

        return {init, draw, reportGpuTime};
    }

    window.PhotonViewerRenderer = Object.freeze({create});
})();