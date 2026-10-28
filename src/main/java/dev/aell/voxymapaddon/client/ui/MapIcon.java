package dev.aell.voxymapaddon.client.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Значок «Карты» — заполненная карта из игры. В квадрате любого размера пиксель текстуры ложится на целое число пикселей
 * экрана (без размытых полупикселей), картинка по центру квадрата.
 */
public final class MapIcon {
   public static final ItemStack STACK = new ItemStack(Items.FILLED_MAP);

   private MapIcon() {
   }

   public static void draw(GuiGraphicsExtractor g, int x, int y, int box) {
      double gs = Math.max(1, Minecraft.getInstance().getWindow().getGuiScale());
      int texel = Math.max(1, (int)Math.floor(box * gs / 16.0));
      float scale = (float)(texel / gs);
      float size = 16.0F * scale;
      float ox = (float)(Math.round((x + (box - size) / 2.0) * gs) / gs);
      float oy = (float)(Math.round((y + (box - size) / 2.0) * gs) / gs);
      g.pose().pushMatrix();
      g.pose().translate(ox, oy);
      g.pose().scale(scale, scale);
      g.item(STACK, 0, 0);
      g.pose().popMatrix();
   }
}
