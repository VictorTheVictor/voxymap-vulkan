package dev.aell.voxymapaddon.client.map;

import dev.aell.voxymapaddon.client.VoxyMapClient;

public final class VoxyShaderPatcher {
   public static final int ENABLED_UNIFORM_LOCATION = 30;
   public static final int GLOBAL_CUTOFF_UNIFORM_LOCATION = 33;
   public static final int APERTURE_CENTER_X_UNIFORM_LOCATION = 34;
   public static final int APERTURE_CENTER_Z_UNIFORM_LOCATION = 35;
   public static final int APERTURE_INNER_CUTOFF_UNIFORM_LOCATION = 36;
   public static final int APERTURE_RADIUS_UNIFORM_LOCATION = 37;
   public static final int ORE_MASK_ENABLED_UNIFORM_LOCATION = 38;
   private static final String VERTEX_DECLARATIONS = "layout(location = 13) out flat float voxymapQuadMinY;\nlayout(location = 14) out flat vec2 voxymapQuadCenterXZ;\n\n";
   private static final String FRAGMENT_DECLARATIONS = "layout(location = 13) in flat float voxymapQuadMinY;\nlayout(location = 14) in flat vec2 voxymapQuadCenterXZ;\nlayout(location = 30) uniform int voxymapCutawayEnabled;\nlayout(location = 33) uniform float voxymapGlobalCutawayY;\nlayout(location = 34) uniform float voxymapApertureCenterX;\nlayout(location = 35) uniform float voxymapApertureCenterZ;\nlayout(location = 36) uniform float voxymapApertureInnerY;\nlayout(location = 37) uniform float voxymapApertureRadius;\nlayout(location = 38) uniform int voxymapOreMaskEnabled;\nlayout(location = 15) in float voxymapWorldY;\nlayout(location = 16) in flat float voxymapLodScale;\nlayout(location = 39) uniform float voxymapLayerY;\nlayout(location = 40) uniform int voxymapLayerOn;\nlayout(location = 17) in vec3 voxymapWorldPos;\nlayout(location = 41) uniform int voxymapFocusMode;\nlayout(location = 42) uniform vec3 voxymapFocusPlayer;\nlayout(location = 43) uniform vec3 voxymapFocusCamera;\nlayout(location = 44) uniform float voxymapFocusRadius;\nlayout(location = 45) uniform vec2 voxymapFocusCenter;\nlayout(location = 46) uniform vec3 voxymapFocusForward;\nlayout(location = 47) uniform float voxymapFocusDepth;\nlayout(location = 48) uniform vec2 voxymapFocusWell;\nlayout(location = 49) uniform float voxymapFocusCut;\nlayout(location = 50) uniform vec3 voxymapLampPos;\nlayout(location = 51) uniform float voxymapLampLevel;\nlayout(binding = %d) uniform sampler2D voxymapOreMask;\n\n"
      .formatted(30);
   private static final String VERTEX_ASSIGNMENT = "    voxymapQuadMinY = quad.basePoint.y + float(baseSectionPos.y << 5);\n    vec3 voxymapQuadFarCorner = quad.basePoint\n        + swizzelDataAxis(quad.axis, vec3(quad.quadSizeAddin * quad.lodScale, 0));\n    voxymapQuadCenterXZ = ((quad.basePoint + voxymapQuadFarCorner) * 0.5\n        + vec3(baseSectionPos << 5)).xz;\n";
   private static final String FRAGMENT_CLIP_ANCHOR = "if (DEPTH_SCALAR_COMPARE(gl_FragCoord.z, texelFetch(depthTex, ivec2(gl_FragCoord.xy), 0).r)) {\n        discard;\n        return;\n    }";
   private static final String FRAGMENT_CLIP = "\n\nif (voxymapFocusMode != 0) {\n    vec2 voxymapFocusD = gl_FragCoord.xy - voxymapFocusCenter;\n    vec3 voxymapToT = voxymapFocusPlayer - voxymapFocusCamera;\n    float voxymapReach = length(voxymapToT);\n    vec3 voxymapAxis = voxymapToT / max(voxymapReach, 0.001);\n    vec3 voxymapRel = voxymapWorldPos - voxymapFocusCamera;\n    float voxymapAlong = dot(voxymapRel, voxymapAxis);\n    float voxymapOff = length(voxymapRel - voxymapAxis * voxymapAlong);\n    bool voxymapFront = dot(voxymapFocusD, voxymapFocusD) < voxymapFocusRadius * voxymapFocusRadius\n        && voxymapWorldPos.y > voxymapFocusCut\n        && voxymapAlong < voxymapReach - 0.3\n        && voxymapOff < voxymapFocusWell.y + (voxymapReach - voxymapAlong) * voxymapFocusWell.x;\n    if (voxymapFront == (voxymapFocusMode == 1)) {\n        discard;\n        return;\n    }\n}\n\nif (voxymapLayerOn != 0 && voxymapWorldY > voxymapLayerY - (voxymapLodScale > 1.5 ? voxymapLodScale : 0.0)) {\n    discard;\n    return;\n}\n\nif (voxymapCutawayEnabled != 0) {\n    float voxymapRoofCutY = voxymapGlobalCutawayY;\n    if (voxymapApertureRadius > 0.0) {\n        float voxymapDistance = distance(voxymapQuadCenterXZ,\n            vec2(voxymapApertureCenterX, voxymapApertureCenterZ));\n        float voxymapApertureBlend = smoothstep(\n            voxymapApertureRadius * 0.55, voxymapApertureRadius, voxymapDistance);\n        voxymapRoofCutY = mix(voxymapApertureInnerY,\n            voxymapGlobalCutawayY, voxymapApertureBlend);\n    }\n    if (voxymapGlobalCutawayY < %s && voxymapQuadMinY >= voxymapRoofCutY) {\n        discard;\n        return;\n    }\n}\n\nif (voxymapOreMaskEnabled != 0) {\n    uint voxymapModelId = getModelId();\n    ivec2 voxymapOreTexel = ivec2(voxymapModelId & 0xFFu, (voxymapModelId >> 8) & 0xFFu);\n    if (texelFetch(voxymapOreMask, voxymapOreTexel, 0).r > 0.5) {\n        colour = vec4(0.55, 0.55, 0.55, colour.a);\n    }\n}"
      .formatted(Float.toString(1.0E8F));
   private static final String LAMP_ANCHOR = "    colour = computeColour(texPos, colour);\n";
   private static final String LAMP = "    if (voxymapLampLevel > 0.0) {\n"
      + "        float voxymapLampL = clamp((voxymapLampLevel - distance(voxymapWorldPos, voxymapLampPos)) / 15.0, 0.0, 1.0);\n"
      + "        float voxymapLampV = voxymapLampL / (4.0 - 3.0 * voxymapLampL);\n"
      + "        vec3 voxymapLit = uint2vec4RGBA(interData.y).rgb;\n"
      + "        float voxymapLitY = max(dot(voxymapLit, vec3(0.299, 0.587, 0.114)), 0.02);\n"
      + "        colour.rgb *= min(max(voxymapLitY, voxymapLampV * 1.35) / voxymapLitY, 8.0);\n"
      + "    }\n";
   private static volatile boolean unsupported = false;

   private VoxyShaderPatcher() {
   }

   public static boolean isSupported() {
      return !unsupported;
   }

   public static String patchSafely(String resource, String source) {
      try {
         return patch(resource, source);
      } catch (IllegalStateException var3) {
         unsupported = true;
         VoxyMapClient.LOGGER.warn("[VoxyMap] Voxy shader layout changed; disabling Nether roof removal and ore masking.", var3);
         return source;
      }
   }

   public static String patch(String resource, String source) {
      if (source == null) {
         return source;
      }

      // исходники Voxy лежат с переводами строк CRLF: без нормализации точки вставки не находились и патч молча не применялся
      source = source.replace("\r\n", "\n");
      if ("voxy:lod/gl46/quads3.vert".equals(resource)) {
         return source.contains("voxymapQuadMinY") ? source : patchVertex(source);
      } else if ("voxy:lod/gl46/quads.frag".equals(resource)) {
         return source.contains("voxymapCutawayEnabled") ? source : patchFragment(source);
      } else {
         return source;
      }
   }

   static String patchVertex(String source) {
      String mainMarker = "void main() {";
      String cornerMarker = "    uint cornerId = gl_VertexID&3;";
      if (source.contains(mainMarker) && source.contains(cornerMarker)) {
         return source.replace(
               mainMarker, "layout(location = 13) out flat float voxymapQuadMinY;\nlayout(location = 14) out flat vec2 voxymapQuadCenterXZ;\nlayout(location = 15) out float voxymapWorldY;\nlayout(location = 16) out flat float voxymapLodScale;\nlayout(location = 17) out vec3 voxymapWorldPos;\nlayout(location = 39) uniform float voxymapLayerY;\nlayout(location = 40) uniform int voxymapLayerOn;\n\n" + mainMarker
            )
            .replace(
               cornerMarker,
               cornerMarker
                  + "\n\n    voxymapLodScale = quad.lodScale;\n    voxymapWorldPos = quad.basePoint + swizzelDataAxis(quad.axis, vec3(quad.quadSizeAddin * (vec2((cornerId>>1)&1u, cornerId&1u) * quad.lodScale), 0)) + vec3(baseSectionPos << 5);\n    voxymapWorldY = voxymapWorldPos.y;\n    voxymapQuadMinY = quad.basePoint.y + float(baseSectionPos.y << 5);\n    vec3 voxymapQuadFarCorner = quad.basePoint\n        + swizzelDataAxis(quad.axis, vec3(quad.quadSizeAddin * quad.lodScale, 0));\n    voxymapQuadCenterXZ = ((quad.basePoint + voxymapQuadFarCorner) * 0.5\n        + vec3(baseSectionPos << 5)).xz;\n    if (voxymapLayerOn != 0 && voxymapQuadMinY > voxymapLayerY) {\n        gl_Position =\n#ifdef USE_NV_JANK\n#ifdef GL_NV_gpu_shader5\n        f16vec4\n#endif\n#endif\n        (vec4(2.0, 2.0, 2.0, 1.0));\n        return;\n    }\n"
            );
      } else {
         throw new IllegalStateException("Unsupported Voxy vertex shader layout");
      }
   }

   static String patchFragment(String source) {
      String mainMarker = "void main() {";
      if (source.contains(mainMarker)
         && source.contains(
            "if (DEPTH_SCALAR_COMPARE(gl_FragCoord.z, texelFetch(depthTex, ivec2(gl_FragCoord.xy), 0).r)) {\n        discard;\n        return;\n    }"
         )) {
         String withDeclarations = source.replace(mainMarker, FRAGMENT_DECLARATIONS + mainMarker);
         // свет от цели фокуса (как фонарь в руке): освещённость блока не ниже, чем от источника уровня voxymapLampLevel
         // над целью — на блок дальше уровень меньше на 1, яркость по кривой игры; цвет блока и тени граней сохраняются
         if (withDeclarations.contains(LAMP_ANCHOR)) {
            withDeclarations = withDeclarations.replace(LAMP_ANCHOR, LAMP_ANCHOR + LAMP);
         }

         return withDeclarations.replace(
            "if (DEPTH_SCALAR_COMPARE(gl_FragCoord.z, texelFetch(depthTex, ivec2(gl_FragCoord.xy), 0).r)) {\n        discard;\n        return;\n    }",
            "if (DEPTH_SCALAR_COMPARE(gl_FragCoord.z, texelFetch(depthTex, ivec2(gl_FragCoord.xy), 0).r)) {\n        discard;\n        return;\n    }"
               + FRAGMENT_CLIP
         );
      } else {
         throw new IllegalStateException("Unsupported Voxy fragment shader layout");
      }
   }
}
