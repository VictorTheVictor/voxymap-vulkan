package dev.aell.voxymapaddon.client.integration;

import dev.aell.voxymapaddon.client.VoxyMapClient;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.loader.api.FabricLoader;

public final class LitematicaPlusBridge {
   private static final String MOD_ID = "litematicaplus";
   private static final int FIELD_COUNT = 11;
   private static final int MAX_PLACEMENTS = 256;
   private static final LitematicaPlusBridge.Accessor ACCESSOR = resolveAccessor();
   private static final long CACHE_NANOS = 100000000L;
   private static boolean failureLogged;
   private static long cachedAtNanos = -4611686018427387904L;
   private static List<LitematicaPlusBridge.Placement> cached = List.of();

   private LitematicaPlusBridge() {
   }

   public static boolean isAvailable() {
      return ACCESSOR != null;
   }

   public static List<LitematicaPlusBridge.Placement> placements() {
      if (ACCESSOR == null) {
         return List.of();
      } else {
         long now = System.nanoTime();
         if (now - cachedAtNanos < 100000000L) {
            return cached;
         } else {
            cachedAtNanos = now;
            cached = query();
            return cached;
         }
      }
   }

   private static List<LitematicaPlusBridge.Placement> query() {
      try {
         if (!(ACCESSOR.placements.invoke(null) instanceof List<?> rows)) {
            return List.of();
         } else {
            List<LitematicaPlusBridge.Placement> result = new ArrayList<>(Math.min(rows.size(), 256));

            for (Object row : rows) {
               if (result.size() >= 256) {
                  break;
               }

               LitematicaPlusBridge.Placement placement = parse(row);
               if (placement != null) {
                  result.add(placement);
               }
            }

            return result;
         }
      } catch (LinkageError | RuntimeException | ReflectiveOperationException var6) {
         logFailure(var6);
         return List.of();
      }
   }

   static LitematicaPlusBridge.Placement parse(Object row) {
      if (!(row instanceof Object[] fields && fields.length >= 11)) {
         return null;
      } else if (fields[0] instanceof String id && fields[1] instanceof String name) {
         for (int var14 = 2; var14 <= 7; var14++) {
            if (!(fields[var14] instanceof Integer)) {
               return null;
            }
         }

         if (fields[8] instanceof Double progress && fields[9] instanceof Boolean selected && fields[10] instanceof Boolean shown) {
            int var18 = (Integer)fields[2];
            int minY = (Integer)fields[3];
            int minZ = (Integer)fields[4];
            int maxX = (Integer)fields[5];
            int maxY = (Integer)fields[6];
            int maxZ = (Integer)fields[7];
            return var18 <= maxX && minY <= maxY && minZ <= maxZ
               ? new LitematicaPlusBridge.Placement(
                  id, name.length() > 96 ? name.substring(0, 96) : name, var18, minY, minZ, maxX, maxY, maxZ, progress, selected, shown
               )
               : null;
         } else {
            return null;
         }
      } else {
         return null;
      }
   }

   public static boolean select(String id) {
      cachedAtNanos = -4611686018427387904L;
      return call(ACCESSOR == null ? null : ACCESSOR.select, id);
   }

   public static boolean openEditor(String id) {
      return call(ACCESSOR == null ? null : ACCESSOR.openEditor, id);
   }

   private static boolean call(Method method, String id) {
      if (method != null && id != null) {
         try {
            return Boolean.TRUE.equals(method.invoke(null, id));
         } catch (LinkageError | RuntimeException | ReflectiveOperationException var3) {
            logFailure(var3);
            return false;
         }
      } else {
         return false;
      }
   }

   private static void logFailure(Throwable exception) {
      if (!failureLogged) {
         failureLogged = true;
         VoxyMapClient.LOGGER.warn("[VoxyMap] Litematica Plus integration call failed: {}", exception.toString());
      }
   }

   private static LitematicaPlusBridge.Accessor resolveAccessor() {
      if (!FabricLoader.getInstance().isModLoaded("litematicaplus")) {
         return null;
      } else {
         try {
            Class<?> api = Class.forName("org.lts.litematicaplus.api.MapApi");
            return new LitematicaPlusBridge.Accessor(
               api.getMethod("placements"), api.getMethod("select", String.class), api.getMethod("openEditor", String.class)
            );
         } catch (LinkageError | RuntimeException | ReflectiveOperationException var1) {
            VoxyMapClient.LOGGER.warn("[VoxyMap] Litematica Plus is installed but its map API is missing: {}", var1.toString());
            return null;
         }
      }
   }

   private record Accessor(Method placements, Method select, Method openEditor) {
   }

   public record Placement(String id, String name, int minX, int minY, int minZ, int maxX, int maxY, int maxZ, double progress, boolean selected, boolean shown) {
      public double centerX() {
         return (this.minX + this.maxX) / 2.0;
      }

      public double centerZ() {
         return (this.minZ + this.maxZ) / 2.0;
      }
   }
}
