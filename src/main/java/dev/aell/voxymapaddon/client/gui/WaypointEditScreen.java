package dev.aell.voxymapaddon.client.gui;

import dev.aell.voxymapaddon.client.map.WaypointManager;
import java.util.Objects;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

public final class WaypointEditScreen extends Screen {
   private final Screen parent;
   private final WaypointForm form;

   private WaypointEditScreen(Screen parent, String titleKey, WaypointEditScreen.FormFactory factory) {
      super(Component.translatable(titleKey));
      this.parent = parent;
      this.form = factory.create(new WaypointForm.Listener() {
         {
            Objects.requireNonNull(WaypointEditScreen.this);
         }

         @Override
         public void saved(WaypointManager.Waypoint waypoint) {
            WaypointEditScreen.this.onClose();
         }

         @Override
         public void cancelled() {
            WaypointEditScreen.this.onClose();
         }

         @Override
         public void teleported() {
            if (WaypointEditScreen.this.minecraft != null) {
               WaypointEditScreen.this.minecraft.setScreenAndShow(null);
            }
         }
      });
   }

   public static WaypointEditScreen create(Screen parent, String worldId, double x, double y, double z) {
      return new WaypointEditScreen(parent, "screen.voxymapaddon.waypoint.add_title", listener -> WaypointForm.create(worldId, x, y, z, listener));
   }

   public static WaypointEditScreen edit(Screen parent, String worldId, WaypointManager.Waypoint waypoint) {
      return new WaypointEditScreen(parent, "screen.voxymapaddon.waypoint.edit_title", listener -> WaypointForm.edit(worldId, waypoint, listener));
   }

   protected void init() {
      for (AbstractWidget widget : this.form.layout(this.font, this.width, this.height, -1)) {
         this.addRenderableWidget(widget);
      }

      this.setInitialFocus(this.form.nameBox());
   }

   public void extractBackground(GuiGraphicsExtractor graphics) {
      // 26.4: мышь и доля тика больше не передаются параметрами
      int mouseX = graphics.mouseX();
      int mouseY = graphics.mouseY();
      float tickDelta = net.minecraft.client.Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
      if (dev.aell.voxymapaddon.client.ui.style.UiStyles.current().vanilla()) {
         // ваниль: размытый внутримировой фон меню
         super.extractBackground(graphics);
         return;
      }

      graphics.fill(0, 0, this.width, this.height, dev.aell.voxymapaddon.client.ui.Ui.DIM);
   }

   public void extractRenderState(GuiGraphicsExtractor graphics) {
      // 26.4: мышь и доля тика больше не передаются параметрами
      int mouseX = graphics.mouseX();
      int mouseY = graphics.mouseY();
      float tickDelta = net.minecraft.client.Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
      this.form.extractPanel(graphics, this.font);
      super.extractRenderState(graphics);
      this.form.extractOverlay(graphics, this.font);
   }

   public boolean keyPressed(KeyEvent event) {
      int key = event.key();
      if ((key == 40 || key == 88) && !(this.getFocused() instanceof Button)) {
         this.form.submit();
         return true;
      } else {
         return super.keyPressed(event);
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

   @FunctionalInterface
   private interface FormFactory {
      WaypointForm create(WaypointForm.Listener var1);
   }
}
