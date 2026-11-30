#version 150

uniform sampler2D SceneDepth;
uniform mat4 InvProjection;
uniform vec2 Viewport;
uniform vec3 CameraInBeam;
uniform vec3 AxisX;
uniform vec3 AxisY;
uniform vec3 AxisZ;
uniform vec4 BeamGeometry;
uniform vec4 LightTint;
uniform float ShadowDepths[49];

out vec4 fragColor;

const int SHADOW_RINGS = 3;
const int SHADOW_SECTORS = 16;
const int MAX_STEPS = 24;
const float TAU = 6.28318530718;
const float DIAGONAL = 0.70710678;

// A circumscribed octagon bounds the ray interval. Density uses the circular cross-section below.
const vec2 BOUNDS[8] = vec2[8](
    vec2(1, 0), vec2(DIAGONAL, DIAGONAL), vec2(0, 1), vec2(-DIAGONAL, DIAGONAL),
    vec2(-1, 0), vec2(-DIAGONAL, -DIAGONAL), vec2(0, -1), vec2(DIAGONAL, -DIAGONAL)
);

vec3 unproject(vec2 ndc, float depth) {
    vec4 p = InvProjection * vec4(ndc, depth * 2.0 - 1.0, 1.0);
    return p.xyz / p.w;
}

vec3 toBeamSpace(vec3 viewVector) {
    return vec3(dot(viewVector, AxisX), dot(viewVector, AxisY), dot(viewVector, AxisZ));
}

bool clipPlane(float value, float rate, inout float start, inout float end) {
    if (abs(rate) < 1e-6) {
        return value >= 0.0;
    }
    float hit = -value / rate;
    if (rate > 0.0) {
        start = max(start, hit);
    } else {
        end = min(end, hit);
    }
    return start < end;
}

float transmission(float depth, float limit) {
    if (limit <= 0.0) {
        return 0.0;
    }
    float penumbra = min(limit, clamp(0.075 * limit, 0.30, 1.5));
    return 1.0 - smoothstep(limit - penumbra, limit, depth);
}

float ringTransmission(int ring, int sector, float azimuthBlend, float depth) {
    if (ring == 0) {
        return transmission(depth, ShadowDepths[0]);
    }
    int base = 1 + (ring - 1) * SHADOW_SECTORS;
    float a = transmission(depth, ShadowDepths[base + sector]);
    float b = transmission(depth, ShadowDepths[base + (sector + 1) % SHADOW_SECTORS]);
    return mix(a, b, azimuthBlend);
}

float beamVisibility(vec2 offset, float radial, float depth) {
    if (radial < 1e-5) {
        return transmission(depth, ShadowDepths[0]);
    }
    float sectorPosition = fract(atan(offset.y, offset.x) / TAU) * float(SHADOW_SECTORS);
    int sector = min(int(sectorPosition), SHADOW_SECTORS - 1);
    float ringPosition = radial * float(SHADOW_RINGS);
    int ring = min(int(ringPosition), SHADOW_RINGS - 1);
    float inner = ringTransmission(ring, sector, fract(sectorPosition), depth);
    float outer = ringTransmission(ring + 1, sector, fract(sectorPosition), depth);
    return mix(inner, outer, fract(ringPosition));
}

void main() {
    vec2 ndc = (gl_FragCoord.xy / Viewport) * 2.0 - 1.0;
    vec3 rayStart = unproject(ndc, 0.0);
    vec3 viewDirection = normalize(unproject(ndc, 0.5) - rayStart);
    vec3 origin = CameraInBeam + toBeamSpace(rayStart);
    vec3 direction = toBeamSpace(viewDirection);

    float scene = texelFetch(SceneDepth, ivec2(gl_FragCoord.xy), 0).r;
    float start = 0.0;
    float end = 10000.0;
    if (scene < 1.0) {
        vec3 occluder = unproject(ndc, scene);
        end = dot(occluder - rayStart, viewDirection) - 0.02;
    }
    if (end <= start
            || !clipPlane(origin.y, direction.y, start, end)
            || !clipPlane(BeamGeometry.w - origin.y, -direction.y, start, end)) {
        discard;
    }

    float radiusAtOrigin = BeamGeometry.x + BeamGeometry.y * origin.y;
    float radiusRate = BeamGeometry.y * direction.y;
    for (int i = 0; i < 8; i++) {
        if (!clipPlane(radiusAtOrigin - dot(BOUNDS[i], origin.xz),
                radiusRate - dot(BOUNDS[i], direction.xz), start, end)) {
            discard;
        }
    }

    float pathLength = end - start;
    int steps = int(clamp(ceil(pathLength * 1.3), 10.0, float(MAX_STEPS)));
    float stepLength = pathLength / float(steps);
    float opticalDepth = 0.0;
    for (int i = 0; i < steps; i++) {
        vec3 p = origin + direction * (start + (float(i) + 0.5) * stepLength);
        float radius = BeamGeometry.x + BeamGeometry.y * p.y;
        float radial = length(p.xz) / radius;
        if (radial >= 1.0) {
            continue;
        }
        float profile = 1.0 - radial * radial;
        float edge = profile * profile;
        float lensFade = smoothstep(0.0, 0.32, p.y);
        float distanceFade = 1.0 - smoothstep(BeamGeometry.z * 0.55, BeamGeometry.z, p.y);
        float dilution = 1.0 / ((1.0 + 0.045 * p.y + 0.0018 * p.y * p.y) * (1.0 + 0.23 * radius));
        opticalDepth += edge * lensFade * distanceFade * dilution * beamVisibility(p.xz, radial, p.y);
    }

    float phase = 0.78 + 0.22 * direction.y * direction.y;
    float density = 0.60 * pow(LightTint.a, 0.85) * phase;
    float opacity = 0.73 * (1.0 - exp(-opticalDepth * density * stepLength));
    if (opacity < 0.002) {
        discard;
    }
    vec3 tint = mix(LightTint.rgb, vec3(1.0), 0.11 * opacity);
    fragColor = vec4(tint, opacity);
}
