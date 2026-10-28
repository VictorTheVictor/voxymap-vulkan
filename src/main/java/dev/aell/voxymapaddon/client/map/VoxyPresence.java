package dev.aell.voxymapaddon.client.map;

import net.fabricmc.loader.api.FabricLoader;

/**
 * Какие большие моды стоят рядом. Карта — дополнение к ним и работает в любом наборе:
 * <ul>
 * <li>Bobby + Voxy — мир рисует Bobby, Voxy включается только для 3D-вида карты;</li>
 * <li>только Voxy — и игру, и карту рисует Voxy, как обычно;</li>
 * <li>только Bobby (или ни того, ни другого) — работает 2D-карта, для 3D карта просит поставить Voxy.</li>
 * </ul>
 * Код, который зовёт классы Voxy, выполняется только при {@link #voxy()}.
 */
public final class VoxyPresence {
   private static final boolean VOXY = FabricLoader.getInstance().isModLoaded("voxy");
   private static final boolean BOBBY = FabricLoader.getInstance().isModLoaded("bobby");

   private VoxyPresence() {
   }

   public static boolean voxy() {
      return VOXY;
   }

   public static boolean bobby() {
      return BOBBY;
   }

   /** Стоят оба: мир рисует Bobby, Voxy нужен только 3D-виду карты. */
   public static boolean voxyOnlyForMap() {
      return VOXY && BOBBY;
   }
}
