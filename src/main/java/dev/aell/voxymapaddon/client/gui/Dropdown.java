package dev.aell.voxymapaddon.client.gui;

import dev.aell.voxymapaddon.client.ui.Shape;
import dev.aell.voxymapaddon.client.ui.Ui;
import dev.aell.voxymapaddon.client.ui.style.UiStyles;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * A button that opens a list of choices under itself. The list is drawn by {@link #extractList} after every other
 * widget of the form, so it lies over the fields below it; while open, clicks on it reach this widget first.
 */
final class Dropdown<T> extends AbstractWidget {
   private static final int ROW = 14;
   private static final int MAX_ROWS = 8;
   private final Font font;
   private final Function<T, Component> label;
   private final Consumer<T> changed;
   private List<T> options;
   private int selected;
   private boolean open;
   private int scroll;

   Dropdown(Font font, int x, int y, int w, int h, Component name, List<T> options, T value, Function<T, Component> label, Consumer<T> changed) {
      super(x, y, w, h, name);
      this.font = font;
      this.label = label;
      this.changed = changed;
      this.setOptions(options, value);
   }

   void setOptions(List<T> options, T value) {
      // may hold null ("nothing" choices), which List.copyOf refuses
      this.options = java.util.Collections.unmodifiableList(new java.util.ArrayList<>(options));
      int index = this.options.indexOf(value);
      this.selected = Math.max(0, index);
      this.open = false;
      this.setMessage(this.options.isEmpty() ? Component.empty() : this.label.apply(this.options.get(this.selected)));
   }

   T value() {
      return this.options.isEmpty() ? null : this.options.get(this.selected);
   }

   boolean isOpen() {
      return this.open;
   }

   void close() {
      this.open = false;
   }

   private int rows() {
      return Math.min(MAX_ROWS, this.options.size());
   }

   private int listTop() {
      return this.getY() + this.height;
   }

   boolean listContains(double x, double y) {
      return this.open && x >= this.getX() && x < this.getX() + this.width && y >= this.listTop() && y < this.listTop() + this.rows() * ROW + 2;
   }

   @Override
   public boolean isMouseOver(double x, double y) {
      return super.isMouseOver(x, y) || this.visible && this.listContains(x, y);
   }

   @Override
   public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
      if (!this.active || !this.visible || event.button() != 1) {
         return false;
      }
      double x = event.x();
      double y = event.y();
      if (this.listContains(x, y)) {
         int index = this.scroll + (int)((y - this.listTop() - 1) / ROW);
         if (index >= 0 && index < this.options.size()) {
            this.selected = index;
            this.setMessage(this.label.apply(this.options.get(index)));
            this.changed.accept(this.options.get(index));
         }
         this.open = false;
         this.playDownSound(Minecraft.getInstance().getSoundManager());
         return true;
      }
      if (super.isMouseOver(x, y)) {
         this.open = !this.open && this.options.size() > 1;
         this.scroll = Math.max(0, Math.min(this.selected - MAX_ROWS / 2, this.options.size() - this.rows()));
         this.playDownSound(Minecraft.getInstance().getSoundManager());
         return true;
      }
      this.open = false;
      return false;
   }

   @Override
   public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
      if (this.listContains(x, y)) {
         this.scroll = Math.max(0, Math.min(this.scroll - (int)Math.signum(scrollY), this.options.size() - this.rows()));
         return true;
      }
      return false;
   }

   @Override
   public void setFocused(boolean focused) {
      super.setFocused(focused);
      if (!focused) {
         this.open = false;
      }
   }

   @Override
   protected void extractWidgetRenderState(GuiGraphicsExtractor g) {
      boolean hover = this.isHovered() && !this.listContains(-1, -1);
      UiStyles.current().labelButton(g, this.font, this.getX(), this.getY(), this.width, this.height, "", hover || this.open ? 1.0F : 0.0F, this.active, 1.0F);
      String text = this.font.plainSubstrByWidth(this.getMessage().getString(), this.width - 22);
      g.text(this.font, text, this.getX() + 6, this.getY() + (this.height - 8) / 2, this.active ? 0xFFFFFFFF : 0xFFA0A0A0, true);
      if (this.options.size() > 1) {
         g.text(this.font, this.open ? "\u25B4" : "\u25BE", this.getX() + this.width - 12, this.getY() + (this.height - 8) / 2, 0xFFD0D0D0, true);
      }
   }

   /** The open list, over everything else of the form. */
   void extractList(GuiGraphicsExtractor g, int mouseX, int mouseY) {
      if (!this.open) {
         return;
      }
      int x = this.getX();
      int y = this.listTop();
      int h = this.rows() * ROW + 2;
      if (UiStyles.current().vanilla()) {
         UiStyles.current().popup(g, x, y, this.width, h, 1.0F);
      } else {
         Shape.fill(g, x, y, this.width, h, Ui.R_CTRL, Ui.PANEL_DEEP);
         Shape.stroke(g, x, y, this.width, h, Ui.R_CTRL, 1.0F, Ui.EDGE);
      }
      for (int r = 0; r < this.rows(); r++) {
         int index = this.scroll + r;
         int ry = y + 1 + r * ROW;
         boolean hover = mouseX >= x && mouseX < x + this.width && mouseY >= ry && mouseY < ry + ROW;
         if (hover) {
            g.fill(x + 1, ry, x + this.width - 1, ry + ROW, 0x30FFFFFF);
         }
         String text = this.font.plainSubstrByWidth(this.label.apply(this.options.get(index)).getString(), this.width - 12);
         g.text(this.font, text, x + 6, ry + 3, index == this.selected ? 0xFFFFD866 : 0xFFFFFFFF, true);
      }
   }

   @Override
   protected void updateWidgetNarration(NarrationElementOutput output) {
      this.defaultButtonNarrationText(output);
   }
}
