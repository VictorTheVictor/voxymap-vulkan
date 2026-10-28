package dev.aell.voxymapaddon.client.gui;

import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerSkin;

public final class PlayerHeadIcon {
   private PlayerHeadIcon() {
   }

   public static Identifier resolveSkinTexture(Minecraft minecraft, UUID uuid) {
      if (minecraft != null && uuid != null && minecraft.getConnection() != null) {
         PlayerInfo info = minecraft.getConnection().getPlayerInfo(uuid);
         if (info == null) {
            return null;
         } else {
            PlayerSkin skin = info.getSkin();
            return skin != null && skin.body() != null ? skin.body().texturePath() : null;
         }
      } else {
         return null;
      }
   }

   public static void draw(GuiGraphicsExtractor g, Identifier skin, int x, int y, int size) {
      draw(g, skin, x, y, size, -1);
   }

   public static void draw(GuiGraphicsExtractor g, Identifier skin, int x, int y, int size, int argbTint) {
      g.blit(RenderPipelines.GUI_TEXTURED, skin, x, y, 8.0F, 8.0F, size, size, 8, 8, 64, 64, argbTint);
      g.blit(RenderPipelines.GUI_TEXTURED, skin, x, y, 40.0F, 8.0F, size, size, 8, 8, 64, 64, argbTint);
   }
}
