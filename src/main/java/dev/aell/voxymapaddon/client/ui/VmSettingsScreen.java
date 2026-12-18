package dev.aell.voxymapaddon.client.ui;

import dev.aell.voxymapaddon.client.bobby.WorldId;
import dev.aell.voxymapaddon.client.gui.MinimapLayoutScreen;
import dev.aell.voxymapaddon.client.map.TeleportCommand;
import dev.aell.voxymapaddon.client.map.VoxyMapSettings;
import dev.aell.voxymapaddon.client.map.WaypointSyncSettings;
import dev.aell.voxymapaddon.client.ui.style.UiStyles;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** Отдельный экран настроек (Mod Menu и команда): центральная стеклянная панель поверх затемнённого мира. */
public final class VmSettingsScreen extends Screen implements SettingsModel.Host {
   private final Screen parent;
   private SettingsPanel panel;
   private long opened = System.nanoTime();
   private long closing;
   private final Fx fx = new Fx();
   private int px;
   private int py;
   private int pw;
   private int ph;

   public VmSettingsScreen(Screen parent) {
      super(Component.translatable("screen.voxymapaddon.config.title"));
      this.parent = parent;
   }

   @Override
   protected void init() {
      if (this.panel == null) {
         this.panel = new SettingsPanel(this);
         this.panel.setOnClose(this::startClose);
      }

      this.opened = System.nanoTime();
      this.panel.reopen();
      this.pw = Math.min(480, this.width);
      this.ph = this.height;
      this.px = 0;
      this.py = 0;
   }

   private void startClose() {
      if (UiStyles.current().vanilla()) {
         // в ванильном дизайне анимаций нет: закрываем сразу
         if (this.closing == 0L) {
            this.closing = System.nanoTime();
            this.minecraft.setScreenAndShow(this.parent);
         }

         return;
      }

      if (this.closing == 0L) {
         this.closing = System.nanoTime();
      }
   }

   @Override
   public void extractBackground(GuiGraphicsExtractor g) {
      // 26.4: мышь и доля тика больше не передаются параметрами
      int mouseX = g.mouseX();
      int mouseY = g.mouseY();
      float delta = net.minecraft.client.Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
      // затемнение рисуем сами в extractRenderState (вместе с анимацией); ванильное размытие не нужно
   }

   private float openProgress() {
      if (UiStyles.current().vanilla()) {
         return 1.0F;
      }

      float t = Math.min(1.0F, (System.nanoTime() - this.opened) / (Ui.OPEN_MS * 1.0E6F));
      float e = 1.0F - (float)Math.pow(1.0F - t, 3.0);
      if (this.closing != 0L) {
         float c = Math.min(1.0F, (System.nanoTime() - this.closing) / 1.6E8F);
         e *= 1.0F - c;
         if (c >= 1.0F) {
            this.minecraft.setScreenAndShow(this.parent);
         }
      }

      return e;
   }

   @Override
   public void extractRenderState(GuiGraphicsExtractor g) {
      // 26.4: мышь и доля тика больше не передаются параметрами
      int mouseX = g.mouseX();
      int mouseY = g.mouseY();
      float delta = net.minecraft.client.Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
      if (UiStyles.current().vanilla()) {
         // ванильный экран настроек: прозрачный фон мира и тайловая панель без анимаций
         this.extractTransparentBackground(g);
         this.panel.render(g, mouseX, mouseY, this.px, this.py, this.pw, this.ph, 1.0F);
         if (this.panel.searchFocused()) {
            this.minecraft.textInputManager().startTextInput(this);
         } else {
            this.minecraft.textInputManager().stopTextInput(this);
         }

         return;
      }

      float e = this.openProgress();
      g.fill(0, 0, this.width, this.height, Ui.withAlpha(0xFF05050A, 0.55F * e));
      float scale = 0.94F + 0.06F * e;
      float cx = this.width / 2.0F;
      float cy = this.height / 2.0F;
      g.pose().pushMatrix();
      g.pose().translate(cx, cy + (1.0F - e) * 10.0F);
      g.pose().scale(scale, scale);
      g.pose().translate(-cx, -cy);
      int mx = Math.round((mouseX - cx) / scale + cx);
      int my = Math.round((mouseY - cy) / scale + cy);
      this.panel.render(g, mx, my, this.px, this.py, this.pw, this.ph, e);
      g.pose().popMatrix();
      if (this.panel.searchFocused()) {
         this.minecraft.textInputManager().startTextInput(this);
      } else {
         this.minecraft.textInputManager().stopTextInput(this);
      }
   }

   private int unscaleX(double x) {
      float scale = 1.0F;
      return (int)x;
   }

   @Override
   public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
      if (this.panel.mouseClicked(event.x(), event.y(), event.button())) {
         return true;
      }

      if (event.button() == 1) {
         this.startClose();
         return true;
      }

      return super.mouseClicked(event, doubleClick);
   }

   @Override
   public boolean mouseReleased(MouseButtonEvent event) {
      return this.panel.mouseReleased(event.x(), event.y(), event.button()) || super.mouseReleased(event);
   }

   @Override
   public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
      return this.panel.mouseScrolled(mouseX, mouseY, scrollY) || super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
   }

   @Override
   public boolean keyPressed(KeyEvent event) {
      if (this.panel.keyPressed(event.key(), event.hasControlDown())) {
         return true;
      }

      if (event.key() == 41) {
         this.startClose();
         return true;
      }

      return super.keyPressed(event);
   }

   @Override
   public boolean charTyped(CharacterEvent event) {
      return this.panel.charTyped(event.codepoint()) || super.charTyped(event);
   }

   @Override
   public void onClose() {
      this.startClose();
   }

   @Override
   public void removed() {
      // ожидание клавиши не должно пережить экран
      SettingsModel.cancelCapture();
      super.removed();
   }

   @Override
   public boolean isPauseScreen() {
      return false;
   }

   // ------------------------------------------------------------------ окружение панели

   @Override
   public String worldId() {
      if (this.minecraft != null && this.minecraft.level != null) {
         WorldId id = WorldId.of(this.minecraft.level);
         return id == null ? null : id.getWorldId();
      }

      return null;
   }

   @Override
   public boolean inMap() {
      return false;
   }

   @Override
   public void editSyncAddress() {
      String world = this.worldId();
      if (world != null) {
         this.minecraft.setScreenAndShow(new PromptScreen(
            this, Component.translatable("screen.voxymapaddon.settings.sync_address"), WaypointSyncSettings.address(world), 120, v -> WaypointSyncSettings.setAddress(world, v)
         ));
      }
   }

   @Override
   public void editSyncPassword() {
      String world = this.worldId();
      if (world != null) {
         this.minecraft.setScreenAndShow(new PromptScreen(
            this, Component.translatable("screen.voxymapaddon.settings.sync_password"), WaypointSyncSettings.password(world), 64, v -> WaypointSyncSettings.setPassword(world, v)
         ));
      }
   }

   @Override
   public void editTeleportCommand() {
      this.minecraft.setScreenAndShow(new PromptScreen(
         this, Component.translatable("screen.voxymapaddon.settings.teleportcommand"), VoxyMapSettings.serverTeleportCommand(), TeleportCommand.MAX_LENGTH,
         VoxyMapSettings::setServerTeleportCommand
      ));
   }

   @Override
   public void editMapGridColor() {
      this.minecraft.setScreenAndShow(new PromptScreen(
         this, Component.translatable("screen.voxymapaddon.settings.mapgrid.color"), VoxyMapSettings.colorHex(VoxyMapSettings.mapGridColor()), 9,
         VoxyMapSettings::setMapGridColor
      ));
   }

   @Override
   public void shareMap() {
      // выбор области делается на самой карте
   }

   @Override
   public void receiveMap() {
   }

   @Override
   public void openMinimapLayout() {
      this.minecraft.setScreenAndShow(new MinimapLayoutScreen(this));
   }
}
