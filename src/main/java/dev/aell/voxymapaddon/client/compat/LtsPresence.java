package dev.aell.voxymapaddon.client.compat;

import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Рядом стоит оригинальный VoxyMap LTS (id "voxymap"). Наш мод его заменяет: вставки Lts*Mixin
 * глушат статические входы LTS, и всё делает наш код.
 */
public final class LtsPresence {
   private static final boolean PRESENT = FabricLoader.getInstance().isModLoaded("voxymap");
   private static final Logger LOGGER = LoggerFactory.getLogger("voxymap");
   private static boolean logged;

   private LtsPresence() {
   }

   public static boolean present() {
      return PRESENT;
   }

   /** Одна строка в лог; зовётся из заглушки старта LTS, то есть только когда он стоит. */
   public static synchronized void logOnce() {
      if (!logged) {
         logged = true;
         LOGGER.info("[VoxyMap] VoxyMap LTS is installed; VoxyMap Addon replaces it");
      }
   }
}
