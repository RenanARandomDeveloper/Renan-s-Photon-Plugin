'use strict';

// Stencil portals. A mask draws into a coverage target (highest alpha per pixel), then pixels above the cutoff open
// the portal's plane; content is drawn only inside or outside it. On a GPU error, portals are turned off and their ops
// are skipped.
(() => {
    const {UNIT} = window.PhotonGl;
    const shaders = window.PhotonShaders;

    function create({gl, tools, buffers}) {
        const portal = {
            broken: false, programs: null, coverage: null, planes: new Map(), width: 0, height: 0,
            // null, {skip: true} (mask that is not drawn) or {skip: false, id, cutoff}
            mask: null,
            // mask or content program that replaces the triangle program
            active: null
        };

        function target(width, height) {
            const texture = gl.createTexture();
            tools.bind(UNIT.SCRATCH, texture);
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

        function releaseTargets() {
            for (const t of [portal.coverage, ...portal.planes.values()]) {
                if (t) {
                    gl.deleteFramebuffer(t.fbo);
                    gl.deleteTexture(t.texture);
                }
            }
            portal.planes.clear();
            portal.coverage = null;
        }

        function fail(error) {
            portal.broken = true;
            portal.mask = portal.mask === null ? null : {skip: true};
            portal.active = null;
            gl.bindFramebuffer(gl.FRAMEBUFFER, null);
            console.warn('stencil portals are not available on this GPU: ' + error);
        }

        // Creates the programs on first use and a coverage target of the frame's size
        function prepare(frame) {
            if (portal.broken) {
                return false;
            }
            try {
                if (portal.programs === null) {
                    portal.programs = {
                        mask: tools.program(shaders.portalMask()),
                        content: tools.program(shaders.portalContent()),
                        plane: tools.program(shaders.portalPlane)
                    };
                }
                if (portal.coverage === null || portal.width !== frame.w || portal.height !== frame.h) {
                    releaseTargets();
                    portal.coverage = target(frame.w, frame.h);
                    portal.width = frame.w;
                    portal.height = frame.h;
                }
                return true;
            } catch (error) {
                fail(error);
                return false;
            }
        }

        // One plane per portal id, cleared on its first use in each frame
        function plane(id, frame) {
            let found = portal.planes.get(id);
            if (found === undefined) {
                found = target(frame.w, frame.h);
                portal.planes.set(id, found);
            }
            if (found.seq !== frame.seq) {
                gl.bindFramebuffer(gl.FRAMEBUFFER, found.fbo);
                gl.colorMask(true, true, true, true);
                gl.clearColor(0, 0, 0, 0);
                gl.clear(gl.COLOR_BUFFER_BIT);
                gl.bindFramebuffer(gl.FRAMEBUFFER, null);
                gl.colorMask(true, true, true, false);
                found.seq = frame.seq;
            }
            return found;
        }

        function useTriangleProgram(p, frame) {
            gl.useProgram(p.program);
            gl.uniform1i(p.uTexels, UNIT.TEXELS);
            gl.uniform1i(p.uTints, UNIT.TINTS);
            gl.uniform2f(p.uFrame, frame.w, frame.h);
            gl.uniform1i(p.uFrameHeight, frame.h);
        }

        function endMask(frame) {
            const mask = portal.mask;
            portal.mask = null;
            portal.active = null;
            if (mask === null || mask.skip) {
                return;
            }
            try {
                const opened = plane(mask.id, frame);
                const p = portal.programs.plane;
                gl.bindFramebuffer(gl.FRAMEBUFFER, opened.fbo);
                gl.disable(gl.BLEND);
                gl.useProgram(p.program);
                tools.bind(UNIT.COVERAGE, portal.coverage.texture);
                gl.uniform1i(p.uCoverage, UNIT.COVERAGE);
                gl.uniform1f(p.uCutoff, mask.cutoff);
                gl.bindVertexArray(buffers.emptyVao);
                gl.drawArrays(gl.TRIANGLES, 0, 3);
            } catch (error) {
                fail(error);
            } finally {
                gl.bindFramebuffer(gl.FRAMEBUFFER, null);
                tools.bind(UNIT.COVERAGE, null);
                gl.colorMask(true, true, true, false);
            }
        }

        // portalOp.a is 'mask', 'in', 'out' or anything else to end the current one
        function op(portalOp, frame) {
            if (portalOp.a === 'mask') {
                portal.mask = {skip: true};
                if (!prepare(frame)) {
                    return;
                }
                try {
                    tools.bind(UNIT.COVERAGE, null);
                    gl.bindFramebuffer(gl.FRAMEBUFFER, portal.coverage.fbo);
                    gl.colorMask(true, true, true, true);
                    gl.disable(gl.BLEND);
                    gl.clearColor(0, 0, 0, 0);
                    gl.clear(gl.COLOR_BUFFER_BIT);
                    gl.enable(gl.BLEND);
                    // overlapping mask fragments keep the highest alpha
                    gl.blendEquation(gl.MAX);
                    gl.blendFunc(gl.ONE, gl.ONE);
                    portal.mask = {skip: false, id: portalOp.id, cutoff: portalOp.c};
                    portal.active = portal.programs.mask;
                    useTriangleProgram(portal.active, frame);
                } catch (error) {
                    fail(error);
                }
            } else if (portalOp.a === 'in' || portalOp.a === 'out') {
                portal.active = null;
                if (portal.broken || portal.coverage === null) {
                    return;
                }
                try {
                    const opened = plane(portalOp.id, frame);
                    const p = portal.programs.content;
                    useTriangleProgram(p, frame);
                    tools.bind(UNIT.PORTAL, opened.texture);
                    gl.uniform1i(p.uPortal, UNIT.PORTAL);
                    gl.uniform1f(p.uInside, portalOp.a === 'in' ? 1 : 0);
                    portal.active = p;
                } catch (error) {
                    fail(error);
                }
            } else if (portal.mask !== null) {
                endMask(frame);
            } else {
                portal.active = null;
            }
        }

        function reset() {
            portal.mask = null;
            portal.active = null;
        }

        function finish() {
            reset();
            gl.bindFramebuffer(gl.FRAMEBUFFER, null);
        }

        return Object.freeze({
            op,
            reset,
            finish,
            // while a mask is open, batches keep its MAX blending
            masking: () => portal.mask !== null,
            skipping: () => portal.mask !== null && portal.mask.skip,
            // the program for the next batch
            program: triangle => portal.active || triangle
        });
    }

    window.PhotonPortals = Object.freeze({create});
})();
