package dev.aell.voxymapaddon.client.map;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;

public final class MinimapHeads {
   private MinimapHeads() {
   }

   /** Зажат ли Tab (или переназначенная клавиша списка игроков) — работает и в игре, и на открытом экране карты. */
   public static boolean isTabDown(Minecraft minecraft) {
      return InputConstants.isKeyDown(43)
         || (minecraft != null && minecraft.options != null && minecraft.options.keyPlayerList.isDown());
   }

   public static boolean shown(Minecraft minecraft) {
      return switch (VoxyMapSettings.radarIcons()) {
         case HEADS -> true;
         case DOTS -> false;
         case HEADS_ON_TAB -> isTabDown(minecraft);
      };
   }
}
