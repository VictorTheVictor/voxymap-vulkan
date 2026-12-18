package dev.aell.voxymapaddon.client.gui;

import dev.aell.voxymapaddon.client.map.MinimapPlacement;
import dev.aell.voxymapaddon.client.map.MinimapRenderer;
import dev.aell.voxymapaddon.client.map.VoxyMapSettings;
import dev.aell.voxymapaddon.client.ui.Ui;
import dev.aell.voxymapaddon.client.ui.style.UiStyles;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

public final class MinimapLayoutScreen extends Screen {
   private static final int BUTTON_WIDTH = 100;
   private static final int BUTTON_HEIGHT = 20;
   private final Screen parent;
   private boolean dragging;
   private double grabOffsetX;
   private double grabOffsetY;
   // направляющие прилипания, пока тянем (NONE — не показывать)
   private int guideX = MinimapPlacement.Snap.NONE;
   private int guideY = MinimapPlacement.Snap.NONE;

   public MinimapLayoutScreen(Screen parent) {
      super(Component.translatable("screen.voxymapaddon.layout.title"));
      this.parent = parent;
   }

   protected void init() {
      int centerX = this.width / 2;
      int y = this.height / 2 + 20;
      this.addRenderableWidget(Button.builder(Component.translatable("gui.done"), pressed -> this.onClose()).bounds(centerX - 100 - 4, y, 100, 20).build());
      this.addRenderableWidget(
         Button.builder(Component.translatable("screen.voxymapaddon.layout.reset"), pressed -> VoxyMapSettings.resetMinimapPosition())
            .bounds(centerX + 4, y, 100, 20)
            .build()
      );
   }

   private int mapSize() {
      return MinimapRenderer.lastDisplaySize();
   }

   private MinimapPlacement.Placement placement() {
      MinimapPlacement.Placement rendered = MinimapRenderer.lastPlacement();
      return rendered != null && VoxyMapSettings.minimapEnabled()
         ? rendered
         : MinimapPlacement.place(
            this.width, this.height, this.mapSize(), 0, VoxyMapSettings.minimapCorner(), VoxyMapSettings.minimapX(), VoxyMapSettings.minimapY(), 0
         );
   }

   public void extractBackground(GuiGraphicsExtractor graphics) {
      // 26.4: мышь и доля тика больше не передаются параметрами
      int mouseX = graphics.mouseX();
      int mouseY = graphics.mouseY();
      float tickDelta = net.minecraft.client.Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
      if (UiStyles.current().vanilla()) {
         // ваниль: размытый внутримировой фон меню
         super.extractBackground(graphics);
         return;
      }

      graphics.fill(0, 0, this.width, this.height, Ui.DIM);
   }

   public void extractRenderState(GuiGraphicsExtractor graphics) {
      // 26.4: мышь и доля тика больше не передаются параметрами
      int mouseX = graphics.mouseX();
      int mouseY = graphics.mouseY();
      float tickDelta = net.minecraft.client.Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
      boolean vanilla = UiStyles.current().vanilla();
      MinimapPlacement.Placement placement = this.placement();
      int size = this.mapSize();
      int x = placement.x() - 3;
      int y = placement.y() - 3;
      int outer = size + 6;
      boolean hot = this.dragging || inside(mouseX, mouseY, placement, size);
      if (this.dragging) {
         if (this.guideX != MinimapPlacement.Snap.NONE) {
            drawDashed(graphics, this.guideX, 0, this.guideX, this.height, vanilla);
         }

         if (this.guideY != MinimapPlacement.Snap.NONE) {
            drawDashed(graphics, 0, this.guideY, this.width, this.guideY, vanilla);
         }
      }

      graphics.outline(x, y, outer, outer, vanilla ? (hot ? 0xFFFFFF55 : 0xFFFFFFFF) : (hot ? Ui.ACCENT : Ui.EDGE));
      graphics.centeredText(this.font, this.title, this.width / 2, this.height / 2 - 26, vanilla ? 0xFFFFFFFF : Ui.TEXT);
      graphics.centeredText(this.font, Component.translatable("screen.voxymapaddon.layout.hint"), this.width / 2, this.height / 2 - 12, vanilla ? 0xFFA0A0A0 : Ui.TEXT_2);
      graphics.centeredText(this.font, Component.translatable("screen.voxymapaddon.layout.snap"), this.width / 2, this.height / 2 - 1, vanilla ? 0xFFA0A0A0 : Ui.TEXT_2);
      super.extractRenderState(graphics);
   }

   /** Пунктир в один пиксель GUI: штрих 4, пробел 4. */
   private static void drawDashed(GuiGraphicsExtractor graphics, int x1, int y1, int x2, int y2, boolean vanilla) {
      int dash = vanilla ? 0xFFFFFF55 : Ui.ACCENT;
      boolean vertical = x1 == x2;
      int length = vertical ? y2 - y1 : x2 - x1;
      for (int step = 0; step < length; step += 8) {
         int end = Math.min(length, step + 4);
         if (vertical) {
            graphics.fill(x1, y1 + step, x1 + 1, y1 + end, dash);
         } else {
            graphics.fill(x1 + step, y1, x1 + end, y1 + 1, dash);
         }
      }
   }

   private static boolean inside(double mouseX, double mouseY, MinimapPlacement.Placement placement, int size) {
      return mouseX >= placement.x() && mouseX < placement.x() + size && mouseY >= placement.y() && mouseY < placement.y() + size;
   }

   public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
      if (super.mouseClicked(event, doubleClick)) {
         return true;
      } else {
         MinimapPlacement.Placement placement = this.placement();
         if (inside(event.x(), event.y(), placement, this.mapSize())) {
            this.dragging = true;
            this.grabOffsetX = event.x() - placement.x();
            this.grabOffsetY = event.y() - placement.y();
            return true;
         } else {
            return false;
         }
      }
   }

   public boolean mouseDragged(MouseButtonEvent event, double deltaX, double deltaY) {
      if (this.dragging) {
         int size = this.mapSize();
         int x = (int)Math.round(event.x() - this.grabOffsetX);
         int y = (int)Math.round(event.y() - this.grabOffsetY);
         this.guideX = MinimapPlacement.Snap.NONE;
         this.guideY = MinimapPlacement.Snap.NONE;
         // Alt — ставить свободно, без прилипания
         if (!event.hasAltDown()) {
            MinimapPlacement.Snap snapX = MinimapPlacement.snap(x, this.width, size);
            MinimapPlacement.Snap snapY = MinimapPlacement.snap(y, this.height, size);
            x = snapX.position();
            y = snapY.position();
            this.guideX = snapX.guide();
            this.guideY = snapY.guide();
         }

         this.moveTo(x, y, false);
         return true;
      } else {
         return super.mouseDragged(event, deltaX, deltaY);
      }
   }

   public boolean mouseReleased(MouseButtonEvent event) {
      if (this.dragging) {
         this.dragging = false;
         this.guideX = MinimapPlacement.Snap.NONE;
         this.guideY = MinimapPlacement.Snap.NONE;
         MinimapPlacement.Placement placement = this.placement();
         this.moveTo(placement.x(), placement.y(), true);
         return true;
      } else {
         return super.mouseReleased(event);
      }
   }

   private void moveTo(double x, double y, boolean persist) {
      int size = this.mapSize();
      VoxyMapSettings.setMinimapPosition(
         MinimapPlacement.fraction((int)Math.round(x), this.width, size), MinimapPlacement.fraction((int)Math.round(y), this.height, size), persist
      );
   }

   public boolean keyPressed(KeyEvent event) {
      int key = event.key();
      int step = event.hasShiftDown() ? 10 : 1;
      int dx = key == 80 ? -step : (key == 79 ? step : 0);
      int dy = key == 82 ? -step : (key == 81 ? step : 0);
      if (dx == 0 && dy == 0) {
         return super.keyPressed(event);
      } else {
         MinimapPlacement.Placement placement = this.placement();
         this.moveTo(placement.x() + dx, placement.y() + dy, true);
         return true;
      }
   }

   public void onClose() {
      if (this.minecraft != null) {
         this.minecraft.setScreenAndShow(this.parent);
      }
   }

   public boolean isPauseScreen() {
      return false;
   }
}
