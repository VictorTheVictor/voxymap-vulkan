package dev.aell.voxymapaddon.client.nav;

import dev.aell.voxymapaddon.client.gui.MapScreen;
import dev.aell.voxymapaddon.client.map.MinimapRenderer;
import dev.aell.voxymapaddon.client.map.VoxyMapCameraController;
import dev.aell.voxymapaddon.client.ui.Ui;
import dev.aell.voxymapaddon.client.ui.style.UiStyle;
import dev.aell.voxymapaddon.client.ui.style.UiStyles;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector4f;

/** Карточка маршрута вверху по центру: способ, цель, остаток пути и времени, подсказка про следующий шаг. */
public final class RouteHud {
   /** Цвета отрезков линии: пешком, вплавь, в лодке, на элитрах, неизвестная местность, обводка. */
   public static final int COLOR_WALK = 0xFFFFD24D;
   public static final int COLOR_SWIM = 0xFF7FD0E0;
   public static final int COLOR_BOAT = 0xFF4FA3FF;
   public static final int COLOR_ELYTRA = 0xFFB58CFF;
   public static final int COLOR_UNKNOWN = 0xFF9A9AA6;
   public static final int COLOR_CASING = 0xC0000000;
   private static final int COLOR_PLANNING = 0xFFA0A0A0;
   private static final double LOOKAHEAD_GROUND = 24.0;
   private static final double LOOKAHEAD_FLIGHT = 80.0;
   private static final double MARKER_LIFT = 1.2;
   private static final double MARKER_RANGE = 1000.0;
   private static final int TOP = 6;
   private static final int PAD = 6;
   private static final int HEIGHT = 30;
   private static final int ARROW_BOX = 16;

   private RouteHud() {
   }

   public static int color(Route.Point point) {
      if (point.unknown()) {
         return COLOR_UNKNOWN;
      }
      return switch (point.mode()) {
         case WALK -> COLOR_WALK;
         case SWIM -> COLOR_SWIM;
         case BOAT -> COLOR_BOAT;
         case ELYTRA -> COLOR_ELYTRA;
      };
   }

   public static void extract(GuiGraphicsExtractor g, Minecraft minecraft) {
      Navigator.Target target = Navigator.target();
      LocalPlayer player = minecraft.player;
      if (target == null || player == null || minecraft.gui.hud.isHidden() || VoxyMapCameraController.isActive()
         || MinimapRenderer.hiddenByScreen(minecraft) || minecraft.gui.screen() instanceof MapScreen) {
         return;
      }
      Route route = Navigator.route();
      RouteProgress.State state = Navigator.progress();
      Font font = minecraft.font;
      double[] ahead = null;
      String title;
      String detail;
      int accent;
      if (route != null && state != null) {
         Route.Point current = route.points().get(state.segment());
         accent = color(current);
         title = Component.translatable("hud.voxymapaddon.route.title", RouteText.mode(current.mode()), target.name(),
            RouteText.distance(state.remaining()), RouteText.duration(state.remainingSeconds())).getString();
         detail = detail(route, state).getString();
         ahead = RouteProgress.pointAhead(route, state.segment(), state.along(), route.flight() ? LOOKAHEAD_FLIGHT : LOOKAHEAD_GROUND);
      } else {
         title = Component.translatable("hud.voxymapaddon.route.target", target.name()).getString();
         detail = Component.translatable("hud.voxymapaddon.route.planning").getString();
         accent = COLOR_PLANNING;
      }
      int textWidth = Math.max(font.width(title), font.width(detail));
      int width = Math.min(g.guiWidth() - 16, textWidth + PAD * 2 + ARROW_BOX + 6);
      int x = (g.guiWidth() - width) / 2;
      UiStyle st = UiStyles.current();
      if (st.vanilla()) {
         st.popup(g, x, TOP, width, HEIGHT, 1.0F); // ваниль: карточка как подсказка, цвет участка несёт стрелка
      } else {
         st.panel(g, x, TOP, width, HEIGHT, 1.0F);
         st.panelEdge(g, x, TOP, HEIGHT, 1.0F);
         g.fill(x, TOP, x + 2, TOP + HEIGHT, Ui.withAlpha(accent, 0.9F)); // полоска цвета участка маршрута
      }
      int textX = x + PAD + ARROW_BOX + 6;
      int textMax = width - (textX - x) - PAD;
      st.text(g, font, fit(font, title, textMax), textX, TOP + 5, st.color(UiStyle.Role.TEXT), 1.0F);
      st.text(g, font, fit(font, detail, textMax), textX, TOP + 17, st.color(UiStyle.Role.MUTED), 1.0F);
      float partial = minecraft.getDeltaTracker().getGameTimeDeltaPartialTick(false);
      double aimX = ahead != null ? ahead[0] : target.x();
      double aimZ = ahead != null ? ahead[2] : target.z();
      double px = Mth.lerp(partial, player.xo, player.getX());
      double pz = Mth.lerp(partial, player.zo, player.getZ());
      float angle = (float)screenAngle(aimX - px, aimZ - pz, player.getViewYRot(partial));
      arrow(g, x + PAD + ARROW_BOX / 2, TOP + HEIGHT / 2, angle, accent);
      if (ahead != null) {
         marker(g, minecraft, ahead, accent);
      }
   }

   /** Вторая строка карточки: что делать дальше. */
   static Component detail(Route route, RouteProgress.State state) {
      if (Navigator.status() == Navigator.Status.PLANNING) {
         return Component.translatable("hud.voxymapaddon.route.planning");
      }
      if (route.flight()) {
         Capabilities caps = Navigator.capabilities();
         return !caps.elytraWorn()
            ? Component.translatable("hud.voxymapaddon.route.elytra.wear")
            : Component.translatable("hud.voxymapaddon.route.elytra.rockets",
               Integer.toString(route.cruiseY()), Integer.toString(route.rocketsNeeded()), Integer.toString(caps.rockets()));
      }
      if (route.direct()) {
         return Component.translatable("hud.voxymapaddon.route.direct");
      }
      RouteProgress.Transition next = state.next();
      if (next == null) {
         return Component.translatable("hud.voxymapaddon.route.follow");
      }
      Component distance = RouteText.distance(next.distance());
      return next.unknown()
         ? Component.translatable("hud.voxymapaddon.route.next.unknown", distance)
         : Component.translatable("hud.voxymapaddon.route.next." + next.to().key(), distance);
   }

   /** Угол стрелки на экране: 0 — цель прямо по взгляду, положительный — вправо. */
   static double screenAngle(double dx, double dz, float yawDegrees) {
      double yaw = Math.toRadians(yawDegrees);
      double forward = dx * -Math.sin(yaw) + dz * Math.cos(yaw);
      double right = dx * -Math.cos(yaw) + dz * -Math.sin(yaw);
      return Math.atan2(right, forward);
   }

   private static String fit(Font font, String text, int maxWidth) {
      if (font.width(text) <= maxWidth) {
         return text;
      }
      String cut = text;
      while (cut.length() > 1 && font.width(cut + "…") > maxWidth) {
         cut = cut.substring(0, cut.length() - 1);
      }
      return cut + "…";
   }

   /** Пиксельная стрелка: тёмный контур под цветной. */
   private static void arrow(GuiGraphicsExtractor g, int centerX, int centerY, float angle, int color) {
      g.pose().pushMatrix();
      g.pose().translate(centerX, centerY);
      g.pose().rotate(angle);
      for (int row = 0; row < 5; row++) {
         g.fill(-row - 1, -7 + row, row + 2, -6 + row, COLOR_CASING);
      }
      for (int row = 0; row < 5; row++) {
         g.fill(-row, -6 + row, row + 1, -5 + row, color);
      }
      g.fill(-2, -2, 3, 7, COLOR_CASING);
      g.fill(-1, -2, 2, 6, color);
      g.pose().popMatrix();
   }

   /** Ромб в мире над точкой впереди по маршруту; дальше 1000 блоков сдвигаем ближе по лучу. */
   private static void marker(GuiGraphicsExtractor g, Minecraft minecraft, double[] point, int color) {
      Camera camera = minecraft.gameRenderer.mainCamera();
      Vec3 cameraPos = camera.position();
      double dx = point[0] - cameraPos.x;
      double dy = point[1] + MARKER_LIFT - cameraPos.y;
      double dz = point[2] - cameraPos.z;
      double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
      if (distance < 2.0) {
         return;
      }
      double shrink = distance > MARKER_RANGE ? MARKER_RANGE / distance : 1.0;
      Matrix4f viewProjection = camera.getViewRotationProjectionMatrix(new Matrix4f());
      Vector4f clip = new Vector4f((float)(dx * shrink), (float)(dy * shrink), (float)(dz * shrink), 1.0F).mul(viewProjection);
      if (clip.w <= 0.05F) {
         return;
      }
      float ndcX = clip.x / clip.w;
      float ndcY = clip.y / clip.w;
      if (Math.abs(ndcX) > 1.0F || Math.abs(ndcY) > 1.0F) {
         return;
      }
      int sx = Math.round((ndcX + 1.0F) * 0.5F * g.guiWidth());
      int sy = Math.round((1.0F - ndcY) * 0.5F * g.guiHeight());
      diamond(g, sx, sy, 5, COLOR_CASING);
      diamond(g, sx, sy, 4, color);
   }

   private static void diamond(GuiGraphicsExtractor g, int centerX, int centerY, int radius, int color) {
      for (int row = -radius; row <= radius; row++) {
         int half = radius - Math.abs(row);
         g.fill(centerX - half, centerY + row, centerX + half + 1, centerY + row + 1, color);
      }
   }
}
