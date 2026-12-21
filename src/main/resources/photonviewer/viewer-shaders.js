'use strict';

// GLSL sources and uniform names of each program; viewer-gl.js compiles them. Frame data layouts are defined by
// GpuRasterizer.java and VectorPen.java.
(() => {
    // a single triangle that covers the viewport, with no vertex buffer
    const FULLSCREEN = `#version 300 es
void main() {
    gl_Position = vec4(float((gl_VertexID << 1) & 2) * 2.0 - 1.0, float(gl_VertexID & 2) * 2.0 - 1.0, 0.0, 1.0);
}`;

    const PRECISION = `precision highp float;
precision highp int;
precision highp usampler2D;
`;

    // frame coordinates have y down, gl_FragCoord has y up
    const PIXEL = `ivec2 pixel(int frameHeight) { return ivec2(int(gl_FragCoord.x), frameHeight - 1 - int(gl_FragCoord.y)); }
`;

    // Instance: aEdge and aCorner.xy are the vertices, aCorner.zw the origin of the texture placement, aSource and
    // aSourceY map pixels to texels, aTint is tint (or solid color) and flags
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

    // Samples like TriRaster.java, in integer math, so GPU and CPU pixels match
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

// round(a * b / 255), as in Java2D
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

// each channel is looked up in the tint row; texels below the first kept alpha are dropped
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

// 8-bit weights and rounding as in TriRaster.java; edge texels repeat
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

    // Stretches a low-resolution layer with Java2D's own bilinear weights (Stretch.java)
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

    // A port of SceneLighting.java; each fragment is one grid cell, stored as B, G, R, A bytes for LAYER_FRAGMENT
    const LIGHTING_COMMON = `#version 300 es
${PRECISION}
precision highp sampler2D;
uniform sampler2D uLights;
uniform sampler2D uFogs;
uniform int uLightCount;
uniform int uFogCount;
uniform vec3 uCamera;
uniform vec3 uForward;
uniform vec3 uRight;
uniform vec3 uUp;
uniform vec2 uFrameSize;
uniform float uFocal;
uniform float uStep;

struct Light {
    vec3 position;
    float range;
    vec3 color;
    float volumetric;
    vec3 axis;
    bool spot;
    float cosOuter;
    float cosInner;
};

Light lightAt(int i) {
    vec4 a = texelFetch(uLights, ivec2(0, i), 0);
    vec4 b = texelFetch(uLights, ivec2(1, i), 0);
    vec4 c = texelFetch(uLights, ivec2(2, i), 0);
    vec4 d = texelFetch(uLights, ivec2(3, i), 0);
    return Light(a.xyz, a.w, b.xyz, b.w, c.xyz, c.w > 0.5, d.x, d.y);
}

// (1 - (d/range)^4)^2 / (d^2 + 1), zero from the range on
float attenuation(float distanceSq, float range) {
    float range2 = range * range;
    if (distanceSq >= range2) {
        return 0.0;
    }
    float ratio = (distanceSq * distanceSq) / (range2 * range2);
    float window = clamp(1.0 - ratio, 0.0, 1.0);
    return window * window / (distanceSq + 1.0);
}

// like smoothstep, but a step when e0 == e1 (undefined in the built-in)
float smooth01(float e0, float e1, float x) {
    if (e1 == e0) {
        return x < e0 ? 0.0 : 1.0;
    }
    float t = clamp((x - e0) / (e1 - e0), 0.0, 1.0);
    return t * t * (3.0 - 2.0 * t);
}

uint to255(float v) {
    return uint(clamp(floor(v * 255.0 + 0.5), 0.0, 255.0));
}

uvec4 cell(vec3 rgb) {
    return uvec4(to255(rgb.b), to255(rgb.g), to255(rgb.r), 255u);
}

// camera ray through the middle of the cell, not normalized
vec3 cellRay() {
    ivec2 at = ivec2(gl_FragCoord.xy);
    float px = (float(at.x) + 0.5) * uStep;
    float py = (float(at.y) + 0.5) * uStep;
    return uForward * uFocal + uRight * (px - uFrameSize.x / 2.0) + uUp * (uFrameSize.y / 2.0 - py);
}
`;

    const GROUND_FRAGMENT = `${LIGHTING_COMMON}
uniform float uAlbedo;
uniform vec3 uScene;
out uvec4 outCell;

void main() {
    outCell = uvec4(0u);
    vec3 d = cellRay();
    if (d.y >= -1e-6) {
        return;
    }
    float t = -uCamera.y / d.y;
    float gx = uCamera.x + d.x * t;
    float gz = uCamera.z + d.z * t;
    if (abs(gx) > 400.0 || abs(gz) > 400.0) {
        return;
    }
    vec3 irradiance = vec3(0.0);
    for (int i = 0; i < uLightCount; i++) {
        Light light = lightAt(i);
        float lx = light.position.x - gx;
        float ly = light.position.y;
        float lz = light.position.z - gz;
        float d2 = lx * lx + ly * ly + lz * lz;
        float att = attenuation(d2, light.range);
        if (att <= 0.0 || ly <= 0.0) {
            continue;
        }
        float inv = 1.0 / sqrt(max(d2, 1e-6));
        float ndl = ly * inv;
        if (light.spot) {
            float cosine = -(lx * inv * light.axis.x + ly * inv * light.axis.y + lz * inv * light.axis.z);
            att *= smooth01(light.cosOuter, light.cosInner, cosine);
        }
        irradiance += light.color * (att * ndl);
    }
    if (irradiance.r <= 0.0 && irradiance.g <= 0.0 && irradiance.b <= 0.0) {
        return;
    }
    // how much brighter than the background the ground gets
    vec3 lit = max(vec3(0.0), 1.0 - (1.0 - uScene) * exp(-uAlbedo * irradiance) - uScene);
    if (lit.r + lit.g + lit.b < 0.004) {
        return;
    }
    outCell = cell(lit);
}`;

    const HAZE_FRAGMENT = `${LIGHTING_COMMON}
uniform float uFogScale;
uniform float uVolumeScale;
uniform float uForwardScattering;
uniform int uFogSteps;
uniform int uVolumePieces;
layout(location = 0) out uvec4 outTransmittance;
layout(location = 1) out uvec4 outScatter;

float phase(float cosTheta, float g) {
    float k = 1.0 + g * g - 2.0 * g * cosTheta;
    return (1.0 - g * g) / (k * sqrt(k));
}

float frac(float v) {
    return v - floor(v);
}

float hash(float x, float y, float z) {
    float px = frac(x * 0.3183099 + 0.1) * 17.0;
    float py = frac(y * 0.3183099 + 0.1) * 17.0;
    float pz = frac(z * 0.3183099 + 0.1) * 17.0;
    return frac(px * py * pz * (px + py + pz));
}

float lerp(float a, float b, float t) {
    return a + (b - a) * t;
}

float valueNoise(vec3 p) {
    vec3 i = floor(p);
    vec3 f = p - i;
    f = f * f * (3.0 - 2.0 * f);
    return lerp(
        lerp(lerp(hash(i.x, i.y, i.z), hash(i.x + 1.0, i.y, i.z), f.x),
            lerp(hash(i.x, i.y + 1.0, i.z), hash(i.x + 1.0, i.y + 1.0, i.z), f.x), f.y),
        lerp(lerp(hash(i.x, i.y, i.z + 1.0), hash(i.x + 1.0, i.y, i.z + 1.0), f.x),
            lerp(hash(i.x, i.y + 1.0, i.z + 1.0), hash(i.x + 1.0, i.y + 1.0, i.z + 1.0), f.x), f.y),
        f.z);
}

// interval of t where o + t * d is inside the spot cone; (1, 0) is empty
vec2 coneRange(vec3 o, vec3 d, vec3 apex, vec3 axis, float cosOuter) {
    vec3 w = o - apex;
    float dA = dot(d, axis);
    float wA = dot(w, axis);
    float c2 = cosOuter * cosOuter;
    float dw = dot(d, w);
    float ww = dot(w, w);
    float a2 = dA * dA - c2;
    float a1 = dA * wA - c2 * dw;
    float a0 = wA * wA - c2 * ww;
    if (abs(a2) < 1e-6) {
        a2 = a2 >= 0.0 ? 1e-6 : -1e-6;
    }
    float disc = a1 * a1 - a2 * a0;
    float lo = -1e9;
    float hi = 1e9;
    if (disc < 0.0) {
        if (a2 < 0.0) {
            return vec2(1.0, 0.0);
        }
    } else {
        float sq = sqrt(disc);
        float q = -(a1 + (a1 >= 0.0 ? sq : -sq));
        float r0 = q / a2;
        float r1 = abs(q) > 1e-12 ? a0 / q : r0;
        if (a2 < 0.0) {
            lo = min(r0, r1);
            hi = max(r0, r1);
        } else if (dA > 0.0) {
            lo = max(r0, r1);
        } else {
            hi = min(r0, r1);
        }
    }
    if (abs(dA) < 1e-6) {
        if (wA < 0.0) {
            return vec2(1.0, 0.0);
        }
    } else if (dA > 0.0) {
        lo = max(lo, -wA / dA);
    } else {
        hi = min(hi, -wA / dA);
    }
    return vec2(lo, hi);
}

vec3 scatterSum = vec3(0.0);

// Integrates one light along the ray, in equal angle steps around the closest point, so samples are denser near the
// light
void scatterLight(Light light, vec3 o, vec3 d, float rayEnd) {
    vec3 r = light.position - o;
    float b = dot(r, d);
    float h2 = max(dot(r, r) - b * b, 0.0);
    float range2 = light.range * light.range;
    if (h2 >= range2) {
        return;
    }
    float halfChord = sqrt(range2 - h2);
    float t0 = max(0.0, b - halfChord);
    float t1 = min(rayEnd, b + halfChord);
    if (t1 <= t0) {
        return;
    }
    bool spot = light.spot;
    // only cones narrower than about 85 degrees clip the interval
    if (spot && light.cosOuter > 0.087) {
        vec2 cone = coneRange(o, d, light.position, light.axis, light.cosOuter);
        t0 = max(t0, cone.x);
        t1 = min(t1, cone.y);
    }
    if (t1 <= t0) {
        return;
    }
    float g = uForwardScattering;
    float h = sqrt(h2 + 1.0);
    float shift = 1.0 / (range2 + 1.0);
    float u0 = t0 - b;
    float u1 = t1 - b;
    int n = spot ? uVolumePieces * 2 : uVolumePieces;
    float phi0 = atan(u0 / h);
    float phi1 = atan(u1 / h);
    float total = 0.0;
    for (int side = 0; side < 2; side++) {
        float a = side == 0 ? u0 : max(u0, 0.0);
        float z = side == 0 ? min(u1, 0.0) : u1;
        if (z <= a) {
            continue;
        }
        float stepAngle = ((side == 0 ? min(phi1, 0.0) : phi1) - (side == 0 ? phi0 : max(phi0, 0.0))) / float(n);
        float tanStep = tan(stepAngle);
        float tanOffset = tan(0.5 * stepAngle);
        float tanA = a / h;
        for (int i = 0; i < n; i++) {
            float tanB = i == n - 1 ? z / h : (tanA + tanStep) / (1.0 - tanA * tanStep);
            float piece = stepAngle / h - shift * h * (tanB - tanA);
            float um = h * (tanA + tanOffset) / (1.0 - tanA * tanOffset);
            tanA = tanB;
            float rm = max(sqrt(um * um + h2), 1e-4);
            float factor = phase(-um / rm, g);
            if (spot) {
                vec3 p = (b + um) * d - r;
                float cosine = dot(p, light.axis) / rm;
                factor *= smooth01(light.cosOuter, light.cosInner, cosine);
            }
            total += max(piece, 0.0) * factor;
        }
    }
    scatterSum += light.color * (light.volumetric * uVolumeScale * total);
}

vec3 inscatter(vec3 p, vec3 d, float g) {
    vec3 sum = vec3(0.0);
    for (int i = 0; i < uLightCount; i++) {
        Light light = lightAt(i);
        vec3 l = light.position - p;
        float d2 = dot(l, l);
        float att = attenuation(d2, light.range);
        if (att <= 0.0) {
            continue;
        }
        float inv = 1.0 / sqrt(max(d2, 1e-6));
        vec3 n = l * inv;
        if (light.spot) {
            float cosine = -(n.x * light.axis.x + n.y * light.axis.y + n.z * light.axis.z);
            att *= smooth01(light.cosOuter, light.cosInner, cosine);
            if (att <= 0.0) {
                continue;
            }
        }
        sum += light.color * (att * phase(n.x * d.x + n.y * d.y + n.z * d.z, g));
    }
    return sum;
}

// Marches one fog volume, a box or sphere of side 1 in local space, and returns the remaining transmittance
float marchFog(int index, vec3 o, vec3 d, float rayEnd, float transmittance) {
    vec4 t0 = texelFetch(uFogs, ivec2(0, index), 0);
    vec4 rowX = texelFetch(uFogs, ivec2(1, index), 0);
    vec4 rowY = texelFetch(uFogs, ivec2(2, index), 0);
    vec4 rowZ = texelFetch(uFogs, ivec2(3, index), 0);
    vec4 t4 = texelFetch(uFogs, ivec2(4, index), 0);
    vec4 t5 = texelFetch(uFogs, ivec2(5, index), 0);
    vec4 t6 = texelFetch(uFogs, ivec2(6, index), 0);
    vec3 fogColor = texelFetch(uFogs, ivec2(7, index), 0).rgb;
    vec3 emission = texelFetch(uFogs, ivec2(8, index), 0).rgb;
    vec3 center = t0.xyz;
    float boundRadius = t0.w;
    vec3 size = t4.xyz;
    bool sphere = t4.w > 0.5;
    vec3 drift = t5.xyz;
    float noiseScale = t5.w;
    float density0 = t6.x;
    float edgeFalloff = t6.y;
    float absorption = t6.z;
    float noiseAmount = t6.w;

    vec3 c = center - o;
    float bb = dot(c, d);
    float h2 = dot(c, c) - bb * bb;
    if (h2 > boundRadius * boundRadius) {
        return transmittance;
    }
    vec3 lo = vec3(dot(rowX.xyz, o) + rowX.w, dot(rowY.xyz, o) + rowY.w, dot(rowZ.xyz, o) + rowZ.w);
    vec3 ld = vec3(dot(rowX.xyz, d), dot(rowY.xyz, d), dot(rowZ.xyz, d));
    float rangeX;
    float rangeY;
    if (sphere) {
        float a = dot(ld, ld);
        float bq = dot(lo, ld);
        float cc = dot(lo, lo) - 0.25;
        float disc = bq * bq - a * cc;
        if (disc < 0.0) {
            return transmittance;
        }
        float s = sqrt(disc);
        rangeX = (-bq - s) / a;
        rangeY = (-bq + s) / a;
    } else {
        vec3 safe = vec3(abs(ld.x) < 1e-8 ? 1e-8 : ld.x, abs(ld.y) < 1e-8 ? 1e-8 : ld.y, abs(ld.z) < 1e-8 ? 1e-8 : ld.z);
        vec3 inverseDir = 1.0 / safe;
        vec3 ta = (-0.5 - lo) * inverseDir;
        vec3 tb = (0.5 - lo) * inverseDir;
        rangeX = max(min(ta.x, tb.x), max(min(ta.y, tb.y), min(ta.z, tb.z)));
        rangeY = min(max(ta.x, tb.x), min(max(ta.y, tb.y), max(ta.z, tb.z)));
    }
    float s0 = max(rangeX, 0.0);
    float s1 = min(rangeY, rayEnd);
    if (s1 <= s0) {
        return transmittance;
    }
    float dt = (s1 - s0) / float(uFogSteps);
    float g = uForwardScattering;
    for (int i = 0; i < uFogSteps && transmittance > 1e-3; i++) {
        float t = s0 + (float(i) + 0.5) * dt;
        vec3 l = lo + t * ld;
        float inside = sphere
            ? 1.0 - 2.0 * sqrt(l.x * l.x + l.y * l.y + l.z * l.z)
            : 1.0 - 2.0 * max(abs(l.x), max(abs(l.y), abs(l.z)));
        float density = density0 * uFogScale * smooth01(0.0, max(edgeFalloff, 1e-3), inside);
        if (noiseAmount > 0.0) {
            vec3 q = (l * size + drift) / noiseScale;
            float n = 0.65 * valueNoise(q) + 0.35 * valueNoise(q * 2.03 + 17.0);
            density *= max(0.0, min(2.0, 1.0 + noiseAmount * (2.0 * n - 1.0)));
        }
        if (density <= 0.0) {
            continue;
        }
        vec3 p = o + t * d;
        vec3 radiance = fogColor * inscatter(p, d, g) + emission;
        float extinction = density * absorption;
        float through = exp(-extinction * dt);
        float k = transmittance * density * (extinction > 1e-5 ? (1.0 - through) / extinction : dt);
        scatterSum += k * radiance;
        transmittance *= through;
    }
    return transmittance;
}

void main() {
    vec3 d = cellRay();
    d /= sqrt(dot(d, d));
    float rayEnd = uCamera.y > 0.0 && d.y < -1e-6 ? -uCamera.y / d.y : 1e9;
    scatterSum = vec3(0.0);
    for (int i = 0; i < uLightCount; i++) {
        Light light = lightAt(i);
        if (light.volumetric > 0.0) {
            scatterLight(light, uCamera, d, rayEnd);
        }
    }
    float transmittance = 1.0;
    for (int i = 0; i < uFogCount; i++) {
        if (transmittance <= 1e-3) {
            break;
        }
        transmittance = marchFog(i, uCamera, d, rayEnd, transmittance);
    }
    if (scatterSum.r > 1e-4 || scatterSum.g > 1e-4 || scatterSum.b > 1e-4) {
        outScatter = cell(1.0 - exp(-min(scatterSum, vec3(3e4))));
    } else {
        outScatter = uvec4(0u);
    }
    outTransmittance = cell(vec3(transmittance));
}`;

    // One instance per line segment or fill triangle (VectorPen.java). Segment quads meet on the miter planes, so a
    // path does not overlap itself.
    const VECTOR_VERTEX = `#version 300 es
${PRECISION}
layout(location = 0) in vec4 aSegment;
layout(location = 1) in vec4 aMiter;
layout(location = 2) in float aHalf;
layout(location = 3) in uvec2 aStyle;
uniform vec2 uFrame;
flat out vec4 vColor;
flat out float vHalf;
flat out vec2 vShape;
flat out int vMode;
out vec3 vEdge;
const float FRINGE = 0.75;
const float FAR = 1.0e4;
void main() {
    uint flags = aStyle.x;
    vec2 p0 = aSegment.xy;
    vec2 p1 = aSegment.zw;
    vec2 pos;
    vec3 edge = vec3(0.0, FAR, FAR);
    int mode = 0;
    vShape = vec2(1.0, 0.0);
    // flags: 1 start cap, 2 end cap, 4 solid triangle, 8 fill rim
    if ((flags & 4u) != 0u) {
        mode = 2;
        pos = gl_VertexID == 0 ? p0 : gl_VertexID == 1 ? p1 : aMiter.xy;
    } else {
        int end = gl_VertexID >> 1;
        float side = (gl_VertexID & 1) == 0 ? -1.0 : 1.0;
        vec2 dir = normalize(p1 - p0);
        vec2 slope = abs(dir);
        vShape = vec2(max(slope.x, slope.y), min(slope.x, slope.y));
        pos = (end == 0 ? p0 : p1) + side * (end == 0 ? aMiter.xy : aMiter.zw);
        if ((flags & 8u) != 0u) {
            mode = 1;
            edge.x = side * FRINGE;
        } else {
            float reach = aHalf + FRINGE;
            edge.x = side * reach;
            if (end == 0 && (flags & 1u) != 0u) {
                pos -= dir * reach;
            } else if (end == 1 && (flags & 2u) != 0u) {
                pos += dir * reach;
            }
            if ((flags & 1u) != 0u) {
                edge.y = dot(pos - p0, dir) + aHalf;
            }
            if ((flags & 2u) != 0u) {
                edge.z = dot(p1 - pos, dir) + aHalf;
            }
        }
    }
    gl_Position = vec4(pos.x / uFrame.x * 2.0 - 1.0, 1.0 - pos.y / uFrame.y * 2.0, 0.0, 1.0);
    uint c = aStyle.y;
    vColor = vec4(float((c >> 16) & 255u), float((c >> 8) & 255u), float(c & 255u), float(c >> 24)) / 255.0;
    vHalf = aHalf;
    vMode = mode;
    vEdge = edge;
}`;

    // Coverage matches Java2D's anti-aliasing: the area of the pixel square on the covered side of each edge
    const VECTOR_FRAGMENT = `#version 300 es
${PRECISION}
flat in vec4 vColor;
flat in float vHalf;
flat in vec2 vShape;
flat in int vMode;
in vec3 vEdge;
out vec4 outColor;

float below(float t) {
    float a = vShape.x;
    float b = vShape.y;
    float h = 0.5 * (a + b);
    t = clamp(t, -h, h);
    if (b < 1.0e-4) {
        return t + 0.5;
    }
    if (abs(t) <= 0.5 * (a - b)) {
        return 0.5 + t / a;
    }
    float u = h - abs(t);
    float tail = u * u / (2.0 * a * b);
    return t > 0.0 ? 1.0 - tail : tail;
}

void main() {
    float cover = 1.0;
    if (vMode == 1) {
        cover = below(-vEdge.x);
    } else if (vMode == 0) {
        cover = max(below(vHalf - vEdge.x) - below(-vHalf - vEdge.x), 0.0) * below(vEdge.y) * below(vEdge.z);
    }
    outColor = vec4(vColor.rgb, vColor.a * cover);
}`;

    // Applies text replacements; each anchor must occur exactly once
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

    const TRIANGLE_UNIFORMS = ['uFrame', 'uTexels', 'uTints', 'uSize', 'uFrameHeight'];
    const LIGHTING_UNIFORMS = ['uLights', 'uFogs', 'uLightCount', 'uFogCount', 'uCamera', 'uForward', 'uRight', 'uUp',
        'uFrameSize', 'uFocal', 'uStep'];

    // Portal programs are variants of the triangle shader, built on first use so a failure only disables portals
    function portalMask() {
        return {
            vertex: TRIANGLE_VERTEX,
            fragment: derive(TRIANGLE_FRAGMENT, [
                ['outColor = vec4(c) / 255.0;', 'outColor = vec4(float(c.a) / 255.0);']
            ]),
            uniforms: TRIANGLE_UNIFORMS
        };
    }

    function portalContent() {
        return {
            vertex: TRIANGLE_VERTEX,
            fragment: derive(TRIANGLE_FRAGMENT, [
                ['uniform int uFrameHeight;',
                    'uniform int uFrameHeight;\nprecision highp sampler2D;\nuniform sampler2D uPortal;\nuniform float uInside;'],
                ['void main() {',
                    'void main() {\n    if ((texelFetch(uPortal, ivec2(gl_FragCoord.xy), 0).r > 0.5) != (uInside > 0.5)) {\n        discard;\n    }']
            ]),
            uniforms: TRIANGLE_UNIFORMS.concat(['uPortal', 'uInside'])
        };
    }

    window.PhotonShaders = Object.freeze({
        triangle: {vertex: TRIANGLE_VERTEX, fragment: TRIANGLE_FRAGMENT, uniforms: TRIANGLE_UNIFORMS},
        layer: {vertex: FULLSCREEN, fragment: LAYER_FRAGMENT, uniforms: ['uLayer', 'uAxes', 'uFrameHeight']},
        vectors: {vertex: VECTOR_VERTEX, fragment: VECTOR_FRAGMENT, uniforms: ['uFrame']},
        ground: {vertex: FULLSCREEN, fragment: GROUND_FRAGMENT, uniforms: [...LIGHTING_UNIFORMS, 'uAlbedo', 'uScene']},
        haze: {
            vertex: FULLSCREEN,
            fragment: HAZE_FRAGMENT,
            uniforms: [...LIGHTING_UNIFORMS, 'uFogScale', 'uVolumeScale', 'uForwardScattering', 'uFogSteps', 'uVolumePieces']
        },
        portalPlane: {vertex: FULLSCREEN, fragment: PORTAL_PLANE_FRAGMENT, uniforms: ['uCoverage', 'uCutoff']},
        portalMask,
        portalContent
    });
})();
