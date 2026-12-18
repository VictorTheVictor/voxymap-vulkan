package dev.aell.voxymapaddon.client.ui;

import dev.aell.voxymapaddon.client.ui.style.UiStyle;
import dev.aell.voxymapaddon.client.ui.style.UiStyles;
import java.util.function.Consumer;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** Небольшое окно ввода строки на стекле: заголовок, поле, «Сохранить» и «Отмена». */
public final class PromptScreen extends Screen {
   private final Screen parent;
   private final String initial;
   private final int maxLength;
   private final Consumer<String> onDone;
   private final Fx fx = new Fx();
   private EditBox box;
   private final long opened = System.nanoTime();
   private int px;
   private int py;
   private int pw;
   private int ph;

   public PromptScreen(Screen parent, Component title, String initial, int maxLength, Consumer<String> onDone) {
      super(title);
      this.parent = parent;
      this.initial = initial == null ? "" : initial;
      this.maxLength = maxLength;
      this.onDone = onDone;
   }

   @Override
   protected void init() {
      this.pw = Math.min(360, this.width - 32);
      this.ph = 118;
      this.px = (this.width - this.pw) / 2;
      this.py = (this.height - this.ph) / 2;
      this.box = new EditBox(this.font, this.px + 18, this.py + 44, this.pw - 36, 20, this.title);
      this.box.setMaxLength(this.maxLength);
      this.box.setValue(this.initial);
      this.box.setBordered(false);
      this.addRenderableWidget(this.box);
      this.setInitialFocus(this.box);
   }

   @Override
   public void extractBackground(GuiGraphicsExtractor g) {
      // 26.4: мышь и доля тика больше не передаются параметрами
      int mouseX = g.mouseX();
      int mouseY = g.mouseY();
      float delta = net.minecraft.client.Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
      if (UiStyles.current().vanilla()) {
         // ваниль: размытый внутримировой фон меню
         super.extractBackground(g);
         return;
      }

      this.extractTransparentBackground(g);
   }

   @Override
   public void extractRenderState(GuiGraphicsExtractor g) {
      // 26.4: мышь и доля тика больше не передаются параметрами
      int mouseX = g.mouseX();
      int mouseY = g.mouseY();
      float delta = net.minecraft.client.Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
      this.fx.frame();
      UiStyle style = UiStyles.current();
      if (style.vanilla()) {
         this.renderVanilla(g, mouseX, mouseY, delta, style);
         return;
      }

      float t = Math.min(1.0F, (System.nanoTime() - this.opened) / 2.2E8F);
      float e = 1.0F - (1.0F - t) * (1.0F - t) * (1.0F - t);
      g.fill(0, 0, this.width, this.height, Ui.withAlpha(Ui.DIM, e));
      g.pose().pushMatrix();
      g.pose().translate(this.width / 2.0F, this.height / 2.0F);
      float s = 0.95F + 0.05F * e;
      g.pose().scale(s, s);
      g.pose().translate(-this.width / 2.0F, -this.height / 2.0F);
      Shape.glass(g, this.px, this.py, this.pw, this.ph, Ui.R_PANEL, Ui.withAlpha(Ui.PANEL_GLASS, e), Shape.KIND_PANEL);
      g.text(this.font, this.title, this.px + 18, this.py + 16, Ui.withAlpha(Ui.TEXT, e));
      // подложка поля
      Shape.fill(g, this.px + 12, this.py + 38, this.pw - 24, 28, Ui.R_CTRL, Ui.withAlpha(Ui.ROW_DEEP, e));
      Shape.stroke(g, this.px + 12, this.py + 38, this.pw - 24, 28, Ui.R_CTRL, 1.0F, Ui.withAlpha(this.box.isFocused() ? Ui.ACCENT : Ui.DIVIDER, e));
      this.box.setX(this.px + 18);
      this.box.setY(this.py + 44);
      this.box.setWidth(this.pw - 36);
      super.extractRenderState(g);
      this.drawButton(g, mouseX, mouseY, this.px + this.pw - 110, this.py + this.ph - 34, 98, 22, Component.translatable("screen.voxymapaddon.ui.save").getString(), true, e);
      this.drawButton(g, mouseX, mouseY, this.px + this.pw - 110 - 90, this.py + this.ph - 34, 82, 22, Component.translatable("gui.cancel").getString(), false, e);
      g.pose().popMatrix();
   }

   /** Ванильный вид: карточка подсказки, обычное поле ввода и ванильные кнопки. Без анимации появления. */
   private void renderVanilla(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta, UiStyle style) {
      style.popup(g, this.px, this.py, this.pw, this.ph, 1.0F);
      g.text(this.font, this.title, this.px + 18, this.py + 16, 0xFFFFFFFF);
      this.box.setBordered(true);
      this.box.setX(this.px + 18);
      this.box.setY(this.py + 42);
      this.box.setWidth(this.pw - 36);
      super.extractRenderState(g);
      int by = this.py + this.ph - 34;
      int sx = this.px + this.pw - 110;
      int cx = sx - 90;
      style.labelButton(g, this.font, sx, by, 98, 22, Component.translatable("screen.voxymapaddon.ui.save").getString(), this.inside(mouseX, mouseY, sx, by, 98, 22) ? 1.0F : 0.0F, true, 1.0F);
      style.labelButton(g, this.font, cx, by, 82, 22, Component.translatable("gui.cancel").getString(), this.inside(mouseX, mouseY, cx, by, 82, 22) ? 1.0F : 0.0F, true, 1.0F);
   }

   private void drawButton(GuiGraphicsExtractor g, int mx, int my, int x, int y, int w, int h, String text, boolean primary, float a) {
      boolean over = mx >= x && mx < x + w && my >= y && my < y + h;
      float hv = dev.aell.voxymapaddon.client.ui.style.UiStyles.current().ease(this.fx, text, over ? 1.0F : 0.0F, Ui.HOVER_MS);
      if (primary) {
         Shape.fill(g, x, y, w, h, Ui.R_CTRL, Ui.withAlpha(Ui.mix(Ui.ACCENT, Ui.lighten(Ui.ACCENT, 0.15F), hv * 0.5F), a));
         g.centeredText(this.font, text, x + w / 2, y + (h - 8) / 2, Ui.withAlpha(0xFFFFFFFF, a));
      } else {
         Shape.fill(g, x, y, w, h, Ui.R_CTRL, Ui.withAlpha(Ui.mix(Ui.ROW, Ui.ROW_HOVER, hv), a));
         Shape.stroke(g, x, y, w, h, Ui.R_CTRL, 1.0F, Ui.withAlpha(Ui.EDGE, a));
         g.centeredText(this.font, text, x + w / 2, y + (h - 8) / 2, Ui.withAlpha(Ui.TEXT, a));
      }
   }

   private boolean inside(double mx, double my, int x, int y, int w, int h) {
      return mx >= x && mx < x + w && my >= y && my < y + h;
   }

   private void confirm() {
      this.onDone.accept(this.box.getValue().trim());
      this.minecraft.setScreenAndShow(this.parent);
   }

   @Override
   public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
      if (event.button() == 1) {
         if (this.inside(event.x(), event.y(), this.px + this.pw - 130, this.py + this.ph - 38, 112, 28)) {
            UiStyles.current().click();
            this.confirm();
            return true;
         }

         if (this.inside(event.x(), event.y(), this.px + this.pw - 230, this.py + this.ph - 38, 92, 28)) {
            UiStyles.current().click();
            this.minecraft.setScreenAndShow(this.parent);
            return true;
         }
      }

      return super.mouseClicked(event, doubleClick);
   }

   @Override
   public boolean keyPressed(KeyEvent event) {
      if (event.key() == 40 || event.key() == 88) {
         UiStyles.current().click();
         this.confirm();
         return true;
      }

      return super.keyPressed(event);
   }

   @Override
   public void onClose() {
      this.minecraft.setScreenAndShow(this.parent);
   }
}
