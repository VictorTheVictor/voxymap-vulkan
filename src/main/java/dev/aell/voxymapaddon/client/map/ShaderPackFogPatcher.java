package dev.aell.voxymapaddon.client.map;

import dev.aell.voxymapaddon.client.VoxyMapClient;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class ShaderPackFogPatcher {
   private static final String UNIFORM_DECLARATION = "#ifndef VOXYMAP_MAP_VIEW_UNIFORM\n#define VOXYMAP_MAP_VIEW_UNIFORM\nuniform float voxymapMapView;\n#endif\n";
   private static final String SENTINEL = "VOXYMAP_MAP_VIEW_UNIFORM";
   private static final String NO_FOG_IN_MAP = "1.0 - clamp(voxymapMapView, 0.0, 1.0)";
   private static final String IN_MAP = "voxymapMapView > 0.5";
   private static final String NO_MAT = "return mat2x3(vec3(0.0), vec3(1.0));";
   private static final String RETURN_VOID = "if (voxymapMapView > 0.5) return;";
   private static final String COMPLEMENTARY_THRESHOLD = "if (fog > 0.01 + 0.0025 * dither) {";
   private static final String COMPLEMENTARY_CAVE = "color = mix(color, vec4(caveFogColor, 0.0), fog);";
   private static final String RETHINKING_THRESHOLD = "if (fog > 0.0) {";
   private static final String RETHINKING_CAVE = "color = mix(color, caveFogColor, fog);";
   private static final String BLOOM_FOG_RESULT = "return 1.0 + bloomFog * bloomFogMult;";
   private static final String NETHER_STORM_GUARD = "if (isEyeInWater != 0) return vec4(0.0);";
   private static final Map<String, List<ShaderPackFogPatcher.Flavor>> FLAVORS_BY_PATH = Map.ofEntries(
      Map.entry(
         "/lib/atmospherics/fog/mainFog.glsl",
         List.of(
            new ShaderPackFogPatcher.Flavor(
               "Complementary", List.of(scaleBefore("if (fog > 0.01 + 0.0025 * dither) {"), scaleBefore("color = mix(color, vec4(caveFogColor, 0.0), fog);"))
            ),
            new ShaderPackFogPatcher.Flavor(
               "Rethinking Voxels", List.of(scaleBefore("if (fog > 0.0) {"), scaleBefore("color = mix(color, caveFogColor, fog);"))
            )
         )
      ),
      Map.entry(
         "/lib/atmospherics/fog/bloomFog.glsl",
         List.of(
            new ShaderPackFogPatcher.Flavor(
               "Complementary / Rethinking Voxels",
               List.of(
                  new ShaderPackFogPatcher.Replace(
                     "return 1.0 + bloomFog * bloomFogMult;", "return 1.0 + bloomFog * bloomFogMult * (1.0 - clamp(voxymapMapView, 0.0, 1.0));"
                  )
               )
            )
         )
      ),
      Map.entry(
         "/lib/atmospherics/netherStorm.glsl",
         List.of(
            new ShaderPackFogPatcher.Flavor(
               "Complementary / Rethinking Voxels",
               List.of(
                  new ShaderPackFogPatcher.Replace(
                     "if (isEyeInWater != 0) return vec4(0.0);", "if (isEyeInWater != 0 || voxymapMapView > 0.5) return vec4(0.0);"
                  )
               )
            )
         )
      ),
      Map.entry(
         "/lib/atmosphere/fog.glsl",
         List.of(
            new ShaderPackFogPatcher.Flavor("Solas", List.of(new ShaderPackFogPatcher.EntryReturn("void getNormalFog(", "if (voxymapMapView > 0.5) return;")))
         )
      ),
      Map.entry(
         "/lib/atmospherics/fog.glsl",
         List.of(new ShaderPackFogPatcher.Flavor("BSL", List.of(new ShaderPackFogPatcher.EntryReturn("void NormalFog(", "if (voxymapMapView > 0.5) return;"))))
      ),
      Map.entry(
         "/global/atmosphere/fog.glsl",
         List.of(
            new ShaderPackFogPatcher.Flavor(
               "Mellow 3.4", List.of(new ShaderPackFogPatcher.EntryReturn("vec3 get_fog_main(", "if (voxymapMapView > 0.5) return Color;"))
            )
         )
      ),
      Map.entry(
         "/global/fog.glsl",
         List.of(
            new ShaderPackFogPatcher.Flavor(
               "Mellow", List.of(new ShaderPackFogPatcher.EntryReturn("vec3 get_fog_main(", "if (voxymapMapView > 0.5) return Color;"))
            )
         )
      ),
      Map.entry(
         "/include/fog/simple_fog.glsl",
         List.of(
            new ShaderPackFogPatcher.Flavor(
               "Photon",
               List.of(
                  new ShaderPackFogPatcher.EntryReturn("float border_fog(", "if (voxymapMapView > 0.5) return 1.0;"),
                  new ShaderPackFogPatcher.EntryReturn("vec4 common_fog(", "if (voxymapMapView > 0.5) return vec4(vec3(0.0), 1.0);"),
                  new ShaderPackFogPatcher.EntryReturn("float common_fog_alpha(", "if (voxymapMapView > 0.5) return 1.0;")
               )
            )
         )
      ),
      Map.entry(
         "/include/fog/overworld/analytic.glsl",
         List.of(
            new ShaderPackFogPatcher.Flavor(
               "Photon",
               List.of(new ShaderPackFogPatcher.EntryReturn("mat2x3 air_fog_analytic(", "if (voxymapMapView > 0.5) return mat2x3(vec3(0.0), vec3(1.0));"))
            )
         )
      ),
      Map.entry(
         "/include/fog/overworld/raymarched.glsl",
         List.of(
            new ShaderPackFogPatcher.Flavor(
               "Photon",
               List.of(new ShaderPackFogPatcher.EntryReturn("mat2x3 raymarch_air_fog(", "if (voxymapMapView > 0.5) return mat2x3(vec3(0.0), vec3(1.0));"))
            )
         )
      ),
      Map.entry(
         "/include/fog/end_fog_vl.glsl",
         List.of(
            new ShaderPackFogPatcher.Flavor(
               "Photon",
               List.of(new ShaderPackFogPatcher.EntryReturn("mat2x3 raymarch_end_fog(", "if (voxymapMapView > 0.5) return mat2x3(vec3(0.0), vec3(1.0));"))
            )
         )
      )
   );
   private static boolean mismatchLogged;

   private static ShaderPackFogPatcher.Replace scaleBefore(String anchor) {
      return new ShaderPackFogPatcher.Replace(anchor, "fog *= 1.0 - clamp(voxymapMapView, 0.0, 1.0);\n        " + anchor);
   }

   private ShaderPackFogPatcher() {
   }

   public static boolean handles(String path) {
      return FLAVORS_BY_PATH.containsKey(path);
   }

   public static String patchSafely(String path, String source) {
      try {
         return patch(path, source);
      } catch (IllegalStateException var3) {
         if (!mismatchLogged) {
            mismatchLogged = true;
            VoxyMapClient.LOGGER.info("[VoxyMap] The shader pack's fog layout was not recognized ({}); leaving its fog unchanged.", path);
         }

         return source;
      }
   }

   public static String patch(String path, String source) {
      List<ShaderPackFogPatcher.Flavor> flavors = FLAVORS_BY_PATH.get(path);
      if (flavors != null && !source.contains("VOXYMAP_MAP_VIEW_UNIFORM")) {
         List<String> tried = new ArrayList<>();

         for (ShaderPackFogPatcher.Flavor flavor : flavors) {
            if (flavor.matches(source)) {
               return "#ifndef VOXYMAP_MAP_VIEW_UNIFORM\n#define VOXYMAP_MAP_VIEW_UNIFORM\nuniform float voxymapMapView;\n#endif\n\n" + flavor.apply(source);
            }

            tried.add(flavor.pack());
         }

         throw new IllegalStateException("Unsupported shader-pack fog layout: " + path + " (tried " + tried + ")");
      } else {
         return source;
      }
   }

   private interface Edit {
      boolean matches(String var1);

      String apply(String var1);
   }

   private record EntryReturn(String prefix, String statement) implements ShaderPackFogPatcher.Edit {
      private int bodyStart(String source) {
         int header = source.indexOf(this.prefix);
         if (header < 0) {
            return -1;
         } else {
            int brace = source.indexOf(123, header + this.prefix.length());
            return brace < 0 ? -1 : brace + 1;
         }
      }

      @Override
      public boolean matches(String source) {
         return this.bodyStart(source) >= 0;
      }

      @Override
      public String apply(String source) {
         int body = this.bodyStart(source);
         return source.substring(0, body) + "\n    " + this.statement + source.substring(body);
      }
   }

   private record Flavor(String pack, List<ShaderPackFogPatcher.Edit> edits) {
      boolean matches(String source) {
         return this.edits.stream().allMatch(edit -> edit.matches(source));
      }

      String apply(String source) {
         String patched = source;

         for (ShaderPackFogPatcher.Edit edit : this.edits) {
            patched = edit.apply(patched);
         }

         return patched;
      }
   }

   private record Replace(String anchor, String replacement) implements ShaderPackFogPatcher.Edit {
      @Override
      public boolean matches(String source) {
         return source.contains(this.anchor);
      }

      @Override
      public String apply(String source) {
         return source.replace(this.anchor, this.replacement);
      }
   }
}
