package dev.aell.voxymapaddon.client.gui;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.aell.voxymapaddon.client.VoxyMapClient;
import dev.aell.voxymapaddon.client.compat.MinecraftCompat;
import dev.aell.voxymapaddon.client.map.FlatMapRenderer;
import dev.aell.voxymapaddon.client.map.NetherRoofController;
import dev.aell.voxymapaddon.client.map.ServerRules;
import dev.aell.voxymapaddon.client.map.VoxyMapCameraController;
import dev.aell.voxymapaddon.client.map.VoxyMapSettings;
import dev.aell.voxymapaddon.client.map.WaypointDisplay;
import dev.aell.voxymapaddon.client.map.WaypointManager;
import dev.aell.voxymapaddon.client.map.WindowMapRenderer;
import dev.aell.voxymapaddon.client.ui.Shape;
import dev.aell.voxymapaddon.client.ui.Ui;
import dev.aell.voxymapaddon.client.ui.style.UiStyle;
import dev.aell.voxymapaddon.client.ui.style.UiStyles;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;

public final class WindowMapScreen extends Screen {
   private static final int HEADER_HEIGHT = 26;
   private static final int MAX_PANEL_WIDTH = 260;
   private static final int MAX_PANEL_HEIGHT = 200;
   private static final int MARGIN = 6;
   private static final int BUTTON_HEIGHT = 18;
   private static final double MIN_PIXELS_PER_BLOCK = 0.125;
   private static final double MAX_PIXELS_PER_BLOCK = 8.0;
   private static final double MIN_BLOCKS_PER_PIXEL = 0.125;
   private static final double MAX_BLOCKS_PER_PIXEL = 256.0;
   private static final double ZOOM_STEP = 1.25;
   private static final double MAX_PITCH_CONTROL = 1.285;
   private static final double MAX_KEYBOARD_SPEED = 640.0;
   private static double pixelsPerBlock = 1.0;
   private static double blocksPerPixel = 4.0;
   private static double yaw = Math.toRadians(45.0);
   private static double pitchControl = 0.68;
   private double centerX;
   private double centerY;
   private double centerZ;
   private boolean following = true;
   private boolean dragging;
   private boolean rotating;
   private long lastFrameNanos;
   private Button modeButton;
   private int panelX;
   private int panelY;
   private int panelWidth;
   private int panelHeight;

   public WindowMapScreen() {
      super(Component.translatable("screen.voxymapaddon.flat.title"));
   }

   protected void init() {
      NetherRoofController.tick(this.minecraft);
      Player player = this.minecraft.player;
      if (player != null && this.following) {
         this.centerX = player.getX();
         this.centerY = player.getY();
         this.centerZ = player.getZ();
      }

      Component centerLabel = Component.translatable("screen.voxymapaddon.flat.center");
      Component fullLabel = Component.translatable("screen.voxymapaddon.flat.open_3d");
      Component modeLabel = modeLabel();
      int centerWidth = this.font.width(centerLabel) + 16;
      int fullWidth = this.font.width(fullLabel) + 16;
      int modeWidth = Math.max(
            this.font.width(Component.translatable("screen.voxymapaddon.flat.mode_3d")), this.font.width(Component.translatable("screen.voxymapaddon.flat.mode_flat"))
         )
         + 16;
      this.panelWidth = Math.min(this.width - 12, 260);
      this.panelHeight = Math.min(this.height - 12, 200);
      this.panelX = (this.width - this.panelWidth) / 2;
      this.panelY = (this.height - this.panelHeight) / 2;
      int buttonY = this.panelY + 4;
      int x = this.panelX + this.panelWidth - 6 - fullWidth;
      this.addRenderableWidget(Button.builder(fullLabel, button -> this.openFullMap()).bounds(x, buttonY, fullWidth, 18).build());
      x -= 4 + centerWidth;
      this.addRenderableWidget(Button.builder(centerLabel, button -> this.following = true).bounds(x, buttonY, centerWidth, 18).build());
      x -= 4 + modeWidth;
      this.modeButton = (Button)this.addRenderableWidget(Button.builder(modeLabel, button -> {
         VoxyMapSettings.toggleWindowMap3d();
         button.setMessage(modeLabel());
      }).bounds(x, buttonY, modeWidth, 18).build());
   }

   private static Component modeLabel() {
      return Component.translatable(VoxyMapSettings.windowMap3d() ? "screen.voxymapaddon.flat.mode_flat" : "screen.voxymapaddon.flat.mode_3d");
   }

   private boolean threeD() {
      return VoxyMapSettings.windowMap3d() && WindowMapRenderer.status() == WindowMapRenderer.Status.READY;
   }

   private List<FormattedCharSequence> footerLines() {
      String key;
      if (!this.threeD() && VoxyMapSettings.windowMap3d()) {
         key = "screen.voxymapaddon.flat.unavailable." + WindowMapRenderer.status().name().toLowerCase(Locale.ROOT);
      } else {
         key = this.threeD() ? "screen.voxymapaddon.flat.hints_3d" : "screen.voxymapaddon.flat.hints";
      }

      return this.font.split(Component.translatable(key), Math.max(1, this.panelWidth - 12));
   }

   private int footerHeight() {
      return this.footerLines().size() * 9 + 6;
   }

   private FlatMapRenderer.View view() {
      return new FlatMapRenderer.View(
         this.panelX + 6,
         this.panelY + 26,
         Math.max(1, this.panelWidth - 12),
         Math.max(1, this.panelHeight - 26 - this.footerHeight()),
         this.centerX,
         this.centerZ,
         pixelsPerBlock
      );
   }

   private VoxyMapCameraController.Pose pose() {
      boolean end = this.minecraft.level != null && "minecraft:the_end".equals(this.minecraft.level.dimension().identifier().toString());
      return VoxyMapCameraController.pose(end, this.centerX, this.centerY, this.centerZ, yaw, pitchControl, blocksPerPixel);
   }

   public void extractBackground(GuiGraphicsExtractor g) {
      // 26.4: мышь и доля тика больше не передаются параметрами
      int mouseX = g.mouseX();
      int mouseY = g.mouseY();
      float delta = net.minecraft.client.Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
      UiStyle st = UiStyles.current();
      if (st.vanilla()) {
         st.bigPanel(g, this.panelX, this.panelY, this.panelWidth, this.panelHeight, 1.0F);
         return;
      }
      Shape.fill(g, this.panelX, this.panelY, this.panelWidth, this.panelHeight, Ui.R_PANEL, Ui.PANEL);
      Shape.stroke(g, this.panelX, this.panelY, this.panelWidth, this.panelHeight, Ui.R_PANEL, 1.0F, Ui.EDGE);
   }

   public void extractRenderState(GuiGraphicsExtractor g) {
      // 26.4: мышь и доля тика больше не передаются параметрами
      int mouseX = g.mouseX();
      int mouseY = g.mouseY();
      float delta = net.minecraft.client.Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
      Player player = this.minecraft.player;
      if (player != null && this.minecraft.level != null) {
         this.moveWithKeyboard();
         if (this.following) {
            this.centerX = player.getX();
            this.centerY = player.getY();
            this.centerZ = player.getZ();
         }

         if (this.modeButton != null) {
            this.modeButton.setMessage(modeLabel());
         }

         FlatMapRenderer.View view = this.view();
         boolean warning = !this.threeD() && VoxyMapSettings.windowMap3d();
         if (this.threeD()) {
            this.extract3d(g, view, player);
         } else {
            FlatMapRenderer.extract(g, this.minecraft, view);
         }

         UiStyle st = UiStyles.current();
         boolean vanilla = st.vanilla();
         if (vanilla) {
            g.outline(view.left() - 1, view.top() - 1, view.width() + 2, view.height() + 2, -16777216);
         } else {
            Shape.stroke(g, view.left() - 1, view.top() - 1, view.width() + 2, view.height() + 2, Ui.R_CARD, 1.0F, Ui.EDGE);
         }
         int titleY = this.panelY + (26 - 9) / 2 + 1;
         if (vanilla) {
            g.text(this.font, this.title, this.panelX + 6, titleY, -1, true);
         } else {
            g.text(this.font, this.title, this.panelX + 6, titleY, Ui.TEXT);
         }
         if (!this.threeD() && view.contains(mouseX, mouseY)) {
            String cursor = (int)Math.floor(view.worldX(mouseX)) + ", " + (int)Math.floor(view.worldZ(mouseY));
            g.text(this.font, cursor, this.panelX + 6 + this.font.width(this.title) + 8, titleY, vanilla ? -5592406 : Ui.TEXT_2);
         }

         int lineY = view.top() + view.height() + 4;

         for (FormattedCharSequence line : this.footerLines()) {
            g.text(this.font, line, this.panelX + 6, lineY, vanilla ? (warning ? -43691 : -5592406) : (warning ? Ui.WARN : Ui.TEXT_3));
            lineY += 9;
         }

         super.extractRenderState(g);
      } else {
         this.onClose();
      }
   }

   private void extract3d(GuiGraphicsExtractor g, FlatMapRenderer.View view, Player player) {
      int scale = Math.max(1, this.minecraft.getWindow().getGuiScale());
      NetherRoofController.updateViewContext(this.minecraft, this.centerX, this.centerY, this.centerZ, blocksPerPixel, Math.min(this.width, this.height));
      WindowMapRenderer.render(this.pose(), view.width() * scale, view.height() * scale);
      GpuTextureView color = WindowMapRenderer.colorView();
      if (color != null) {
         g.blit(color, WindowMapRenderer.sampler(), view.left(), view.top(), view.left() + view.width(), view.top() + view.height(), 0.0F, 1.0F, 1.0F, 0.0F);
         g.enableScissor(view.left(), view.top(), view.left() + view.width(), view.top() + view.height());
         String worldId = this.minecraft.level == null ? null : this.worldId();
         if (worldId != null && VoxyMapSettings.waypointsEnabled()) {
            for (WaypointManager.Waypoint waypoint : WaypointManager.visibleForWorld(worldId, WaypointDisplay.Surface.MAP)) {
               int[] point = project(view, waypoint.x(), waypoint.y(), waypoint.z());
               if (point != null) {
                  this.drawMarker(g, point[0], point[1], waypoint.color(), waypoint.name());
               }
            }
         }

         boolean radar = ServerRules.radarAllowed();
         for (Player other : this.minecraft.level.players()) {
            if (radar && other != player && !other.isInvisibleTo(player)) {
               int[] point = project(view, other.getX(), other.getY(), other.getZ());
               if (point != null) {
                  this.drawMarker(g, point[0], point[1], -40236, other.getName().getString());
               }
            }
         }

         int[] self = project(view, player.getX(), player.getY(), player.getZ());
         if (self != null) {
            boolean van = dev.aell.voxymapaddon.client.ui.style.UiStyles.current().vanilla();
            g.fill(self[0] - 3, self[1] - 3, self[0] + 4, self[1] + 4, van ? 0xFF000000 : Ui.PANEL_DEEP);
            g.fill(self[0] - 2, self[1] - 2, self[0] + 3, self[1] + 3, van ? 0xFFFFFFFF : Ui.ACCENT);
         }

         g.disableScissor();
      }
   }

   private void drawMarker(GuiGraphicsExtractor g, int x, int y, int color, String name) {
      UiStyle st = UiStyles.current();
      g.fill(x - 3, y - 3, x + 4, y + 4, st.vanilla() ? -16777216 : Ui.PANEL_DEEP);
      g.fill(x - 2, y - 2, x + 3, y + 3, color);
      int nameWidth = this.font.width(name);
      int nameX = x - nameWidth / 2;
      int nameY = y - 14;
      if (st.vanilla()) {
         st.nameplate(g, this.font, name, nameX, nameY, -1, 1.0F);
         return;
      }
      Shape.fill(g, nameX - 3, nameY - 2, nameWidth + 6, 12, Ui.R_ROW, Ui.PANEL);
      Shape.stroke(g, nameX - 3, nameY - 2, nameWidth + 6, 12, Ui.R_ROW, 1.0F, Ui.EDGE);
      g.text(this.font, name, nameX, nameY, Ui.TEXT);
   }

   private static int[] project(FlatMapRenderer.View view, double x, double y, double z) {
      double[] ndc = WindowMapRenderer.project(x, y, z);
      if (ndc == null) {
         return null;
      } else {
         double sx = view.left() + (ndc[0] + 1.0) * 0.5 * view.width();
         double sy = view.top() + (1.0 - ndc[1]) * 0.5 * view.height();
         return !view.contains(sx, sy) ? null : new int[]{(int)Math.round(sx), (int)Math.round(sy)};
      }
   }

   private String worldId() {
      dev.aell.voxymapaddon.client.bobby.WorldId identifier = dev.aell.voxymapaddon.client.bobby.WorldId.of(this.minecraft.level);
      return identifier == null ? null : identifier.getWorldId();
   }

   private void moveWithKeyboard() {
      long now = System.nanoTime();
      double dt = this.lastFrameNanos == 0L ? 0.016666666666666666 : Math.min(0.08, (now - this.lastFrameNanos) / 1.0E9);
      this.lastFrameNanos = now;
      double forward = (!keyDown(26) && !keyDown(82) ? 0.0 : 1.0) - (!keyDown(22) && !keyDown(81) ? 0.0 : 1.0);
      double strafe = (!keyDown(4) && !keyDown(80) ? 0.0 : 1.0) - (!keyDown(7) && !keyDown(79) ? 0.0 : 1.0);
      double length = Math.hypot(forward, strafe);
      if (length != 0.0 && !this.dragging) {
         forward /= Math.max(1.0, length);
         strafe /= Math.max(1.0, length);
         this.following = false;
         double boost = !keyDown(225) && !keyDown(229) ? 1.0 : 2.5;
         double blocks = this.threeD() ? blocksPerPixel : 1.0 / pixelsPerBlock;
         double speed = Math.min(Math.max(12.0, blocks * 76.0), 640.0) * boost * VoxyMapSettings.cameraSpeedMultiplier() * dt;
         if (this.threeD()) {
            this.centerX = this.centerX + (-Math.sin(yaw) * forward + Math.cos(yaw) * strafe) * speed;
            this.centerZ = this.centerZ + (Math.cos(yaw) * forward + Math.sin(yaw) * strafe) * speed;
         } else {
            this.centerX -= strafe * speed;
            this.centerZ -= forward * speed;
         }
      }
   }

   private static boolean keyDown(int key) {
      return InputConstants.isKeyDown(key);
   }

   public boolean mouseClicked(MouseButtonEvent event, boolean isInside) {
      if (super.mouseClicked(event, isInside)) {
         return true;
      } else if (!this.view().contains(event.x(), event.y())) {
         return false;
      } else if (event.button() == 1) {
         this.dragging = true;
         return true;
      } else if (event.button() == 3 && this.threeD()) {
         this.rotating = true;
         return true;
      } else {
         return false;
      }
   }

   public boolean mouseReleased(MouseButtonEvent event) {
      if (event.button() == 1 && this.dragging) {
         this.dragging = false;
         return true;
      } else if (event.button() == 3 && this.rotating) {
         this.rotating = false;
         return true;
      } else {
         return super.mouseReleased(event);
      }
   }

   public boolean mouseDragged(MouseButtonEvent event, double deltaX, double deltaY) {
      if (this.rotating) {
         yaw += deltaX * 0.01;
         pitchControl = dev.aell.voxymapaddon.client.compat.Clamp.clamp(pitchControl + deltaY * 0.006, 0.0, 1.285);
         return true;
      } else if (this.dragging) {
         this.following = false;
         if (this.threeD()) {
            VoxyMapCameraController.Pose pose = this.pose();
            double range = Math.sqrt(square(pose.x() - this.centerX) + square(pose.y() - this.centerY) + square(pose.z() - this.centerZ));
            double perPixel = 2.0 * range * Math.tan(Math.toRadians(pose.fov()) / 2.0) / this.view().height();
            double alongView = perPixel / Math.max(0.2, Math.sin(Math.toRadians(pose.pitch())));
            this.centerX = this.centerX + (Math.cos(yaw) * deltaX * perPixel - Math.sin(yaw) * deltaY * alongView);
            this.centerZ = this.centerZ + (Math.sin(yaw) * deltaX * perPixel + Math.cos(yaw) * deltaY * alongView);
         } else {
            this.centerX = this.centerX - deltaX / pixelsPerBlock;
            this.centerZ = this.centerZ - deltaY / pixelsPerBlock;
         }

         return true;
      } else {
         return super.mouseDragged(event, deltaX, deltaY);
      }
   }

   private static double square(double value) {
      return value * value;
   }

   public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
      if (scrollY == 0.0) {
         return true;
      } else if (this.threeD()) {
         blocksPerPixel = dev.aell.voxymapaddon.client.compat.Clamp.clamp(blocksPerPixel * Math.pow(0.82, scrollY), 0.125, 256.0);
         return true;
      } else {
         FlatMapRenderer.View before = this.view();
         double anchorX = before.worldX(mouseX);
         double anchorZ = before.worldZ(mouseY);
         double zoomed = dev.aell.voxymapaddon.client.compat.Clamp.clamp(pixelsPerBlock * Math.pow(1.25, scrollY), 0.125, 8.0);
         if (zoomed == pixelsPerBlock) {
            return true;
         } else {
            pixelsPerBlock = zoomed;
            if (before.contains(mouseX, mouseY) && !this.following) {
               FlatMapRenderer.View after = this.view();
               this.centerX = this.centerX + (anchorX - after.worldX(mouseX));
               this.centerZ = this.centerZ + (anchorZ - after.worldZ(mouseY));
            }

            return true;
         }
      }
   }

   public boolean keyPressed(KeyEvent event) {
      int keyCode = event.key();
      if (keyCode == 41 || VoxyMapClient.isOpenMapKey(event)) {
         this.onClose();
         return true;
      } else if (keyCode == 6) {
         this.following = true;
         return true;
      } else {
         return keyCode != 26 && keyCode != 22 && keyCode != 4 && keyCode != 7 && keyCode != 82 && keyCode != 81 && keyCode != 80 && keyCode != 79
            ? super.keyPressed(event)
            : true;
      }
   }

   private void openFullMap() {
      MinecraftCompat.showScreen(this.minecraft, new MapScreen());
   }

   public void tick() {
      NetherRoofController.tick(this.minecraft);
   }

   public void removed() {
      NetherRoofController.deactivate();
      WindowMapRenderer.release();
      super.removed();
   }

   public boolean isPauseScreen() {
      return false;
   }

   public boolean isInGameUi() {
      return true;
   }
}
