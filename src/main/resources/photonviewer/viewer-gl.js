'use strict';

(() => {
    // One texture unit per use, shared by all parts. SCRATCH is for creating and filling textures without disturbing
    // the units of a draw.
    const UNIT = Object.freeze({
        TEXELS: 0, TINTS: 1, LAYER: 2, AXES: 3, PORTAL: 4, COVERAGE: 5, SCRATCH: 7, LIGHTS: 8, FOGS: 9
    });

    function create(gl) {
        function compile(type, source) {
            const shader = gl.createShader(type);
            gl.shaderSource(shader, source);
            gl.compileShader(shader);
            if (!gl.getShaderParameter(shader, gl.COMPILE_STATUS)) {
                throw new Error('shader: ' + gl.getShaderInfoLog(shader));
            }
            return shader;
        }

        // Compiles one of the programs of viewer-shaders.js; each uniform location is stored under its name
        function program({vertex, fragment, uniforms}) {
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

        function bind(unit, texture) {
            gl.activeTexture(gl.TEXTURE0 + unit);
            gl.bindTexture(gl.TEXTURE_2D, texture);
        }

        function nearest(width, height, format) {
            const t = gl.createTexture();
            bind(UNIT.SCRATCH, t);
            gl.texStorage2D(gl.TEXTURE_2D, 1, format, width, height);
            gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.NEAREST);
            gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.NEAREST);
            return t;
        }

        // Read with texelFetch as unsigned integers: textures, tint tables, layers and stretch weights
        function integerTexture(width, height, format = gl.RGBA8UI) {
            return nearest(width, height, format);
        }

        function floatTexture(width, height) {
            return nearest(width, height, gl.RGBA32F);
        }

        function upload(texture, width, height, bytes, x = 0, y = 0) {
            bind(UNIT.SCRATCH, texture);
            gl.pixelStorei(gl.UNPACK_ALIGNMENT, 4);
            gl.texSubImage2D(gl.TEXTURE_2D, 0, x, y, width, height, gl.RGBA_INTEGER, gl.UNSIGNED_BYTE, bytes);
        }

        return Object.freeze({program, integerTexture, floatTexture, upload, bind});
    }

    window.PhotonGl = Object.freeze({UNIT, create});
})();
