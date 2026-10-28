package dev.aell.voxymapaddon.client.map;

import dev.aell.voxymapaddon.client.VoxyMapClient;
import java.lang.reflect.Field;
import me.cortex.voxy.client.config.VoxyConfig;

public final class VoxyBridge {
   /** Поле настройки тумана Voxy — ищется лениво и только когда Voxy стоит (иначе класс его конфига не загрузить). */
   private static final class Holder {
      static final Field FOG_FIELD = resolveFogField();
      static final boolean STRING_FOG_MODE = FOG_FIELD != null && FOG_FIELD.getType() == String.class;
   }
   private static boolean previousCaptured;
   private static Object previousFogValue;
   private static boolean accessFailureLogged;

   private VoxyBridge() {
   }

   public static void suppressEnvironmentalFogForMap() {
      if (!VoxyPresence.voxy()) {
         return;
      }

      if (Holder.FOG_FIELD != null) {
         if (!VoxyMapSettings.fogSuppressionActive()) {
            restoreEnvironmentalFogAfterMap();
         } else {
            try {
               VoxyConfig config = VoxyConfig.CONFIG;
               if (config == null) {
                  return;
               }

               Object current = Holder.FOG_FIELD.get(config);
               if (!previousCaptured) {
                  previousFogValue = current;
                  previousCaptured = true;
               }

               Object disabled = Holder.STRING_FOG_MODE ? "off" : Boolean.FALSE;
               if (!disabled.equals(current)) {
                  Holder.FOG_FIELD.set(config, disabled);
               }
            } catch (RuntimeException | IllegalAccessException var3) {
               logAccessFailure(var3);
            }
         }
      }
   }

   public static void restoreEnvironmentalFogAfterMap() {
      if (!VoxyPresence.voxy()) {
         return;
      }

      if (previousCaptured && Holder.FOG_FIELD != null) {
         try {
            VoxyConfig config = VoxyConfig.CONFIG;
            if (config != null) {
               Holder.FOG_FIELD.set(config, previousFogValue);
            }
         } catch (RuntimeException | IllegalAccessException var4) {
            logAccessFailure(var4);
         } finally {
            previousCaptured = false;
            previousFogValue = null;
         }
      }
   }

   private static Field resolveFogField() {
      for (String name : new String[]{"useEnvironmentalFog", "fogMode"}) {
         try {
            return VoxyConfig.class.getField(name);
         } catch (NoSuchFieldException var5) {
         }
      }

      VoxyMapClient.LOGGER.info("[VoxyMap] Voxy has no configurable environmental fog field; no override is needed.");
      return null;
   }

   private static void logAccessFailure(Exception exception) {
      if (!accessFailureLogged) {
         accessFailureLogged = true;
         VoxyMapClient.LOGGER.warn("[VoxyMap] Could not temporarily change Voxy fog settings.", exception);
      }
   }
}
