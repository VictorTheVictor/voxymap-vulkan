package dev.aell.voxymapaddon.client.integration;

import dev.aell.voxymapaddon.client.compat.MinecraftCompat;
import dev.aell.voxymapaddon.client.gui.MapScreen;
import dev.aell.voxymapaddon.client.ui.Shape;
import dev.aell.voxymapaddon.client.ui.Ui;
import dev.aell.voxymapaddon.client.ui.style.UiStyle;
import dev.aell.voxymapaddon.client.ui.style.UiStyles;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

public final class VoxyMapReturnOverlay {
   private static final int BUTTON_HEIGHT = 24;
   private static final int BUTTON_MARGIN = 12;

   private VoxyMapReturnOverlay() {
   }

   public static void render(GuiGraphicsExtractor g, int width, int mouseX, int mouseY) {
      Minecraft client = Minecraft.getInstance();
      String label = Component.translatable("overlay.voxymapaddon.return_3d").getString();
      int buttonWidth = Math.min(180, Math.max(120, client.font.width(label) + 34));
      int x = width - buttonWidth - 12;
      int y = 12;
      boolean hovered = contains(width, mouseX, mouseY);
      UiStyle st = UiStyles.current();
      if (st.vanilla()) {
         st.labelButton(g, client.font, x, y, buttonWidth, BUTTON_HEIGHT, label, hovered ? 1.0F : 0.0F, true, 1.0F);
         return;
      }
      Shape.fill(g, x, y, buttonWidth, 24, Ui.R_CARD, hovered ? Ui.CHROME : Ui.PANEL_GLASS);
      Shape.stroke(g, x, y, buttonWidth, 24, Ui.R_CARD, 1.0F, hovered ? Ui.withAlpha(Ui.ACCENT, 0.7F) : Ui.EDGE);
      g.fill(x + 2, y + 4, x + 4, y + 20, Ui.ACCENT);
      int iconX = x + 12;
      int iconY = y + 12;
      g.fill(iconX - 6, iconY - 3, iconX - 2, iconY + 3, Ui.TEXT_3);
      g.fill(iconX - 1, iconY - 6, iconX + 3, iconY, Ui.TEXT_2);
      g.fill(iconX + 2, iconY - 2, iconX + 6, iconY + 5, Ui.ACCENT);
      g.text(client.font, label, x + 26, y + 8, Ui.TEXT);
   }

   public static boolean click(int width, double mouseX, double mouseY) {
      if (!contains(width, mouseX, mouseY)) {
         return false;
      } else {
         UiStyles.current().click();
         MinecraftCompat.showScreen(Minecraft.getInstance(), new MapScreen());
         return true;
      }
   }

   private static boolean contains(int width, double mouseX, double mouseY) {
      Minecraft client = Minecraft.getInstance();
      String label = Component.translatable("overlay.voxymapaddon.return_3d").getString();
      int buttonWidth = Math.min(180, Math.max(120, client.font.width(label) + 34));
      int x = width - buttonWidth - 12;
      int y = 12;
      return mouseX >= x && mouseX <= x + buttonWidth && mouseY >= y && mouseY <= y + 24;
   }
}
