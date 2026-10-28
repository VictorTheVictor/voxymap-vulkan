package dev.aell.voxymapaddon.client.map;

import dev.aell.voxymapaddon.client.gui.WaypointIcons;
import dev.aell.voxymapaddon.client.integration.LitematicaPlusBridge;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;

public final class FlatMapRenderer {
   private static final int GRID_COLOR = 587202559;
   private static final int MIN_GRID_PIXELS = 6;

   private FlatMapRenderer() {
   }

   public static void extract(GuiGraphicsExtractor g, Minecraft minecraft, FlatMapRenderer.View view) {
      Player player = minecraft.player;
      if (player != null && minecraft.level != null) {
         FlatMapTerrain.update(minecraft);
         g.enableScissor(view.left(), view.top(), view.left() + view.width(), view.top() + view.height());
         drawTerrain(g, view);
         drawChunkGridIfEnabled(g, view);
         drawSchematics(g, view);
         drawWaypoints(g, minecraft, view);
         drawMobs(g, minecraft, view, player);
         drawPlayers(g, minecraft, view, player);
         double selfEx = view.screenX(player.getX());
         double selfEy = view.screenY(player.getZ());
         int selfX = (int)Math.round(selfEx);
         int selfY = (int)Math.round(selfEy);
         float selfHeadYaw = player.getYHeadRot();
         if (VoxyMapSettings.viewCones().self()) {
            MinimapRenderer.drawFacingIndicator(g, selfX, selfY, selfHeadYaw);
         }

         MinimapRenderer.drawDirectionalArrow(
            g,
            (float)selfEx,
            (float)selfEy,
            PlayerViewConeGeometry.directionX(selfHeadYaw),
            PlayerViewConeGeometry.directionZ(selfHeadYaw),
            5.2F,
            -11147265,
            -16119278
         );
         g.disableScissor();
      }
   }

   private static void drawTerrain(GuiGraphicsExtractor g, FlatMapRenderer.View view) {
      int size = 128;
      int minRegionX = Math.floorDiv((int)Math.floor(view.worldX(view.left())), size);
      int maxRegionX = Math.floorDiv((int)Math.floor(view.worldX(view.left() + view.width())), size);
      int minRegionZ = Math.floorDiv((int)Math.floor(view.worldZ(view.top())), size);
      int maxRegionZ = Math.floorDiv((int)Math.floor(view.worldZ(view.top() + view.height())), size);

      for (int regionZ = minRegionZ; regionZ <= maxRegionZ; regionZ++) {
         for (int regionX = minRegionX; regionX <= maxRegionX; regionX++) {
            Identifier texture = FlatMapTerrain.regionTexture(regionX, regionZ);
            if (texture != null) {
               int x0 = (int)Math.round(view.screenX((double)regionX * size));
               int x1 = (int)Math.round(view.screenX((double)(regionX + 1) * size));
               int y0 = (int)Math.round(view.screenY((double)regionZ * size));
               int y1 = (int)Math.round(view.screenY((double)(regionZ + 1) * size));
               if (x1 > x0 && y1 > y0) {
                  g.blit(RenderPipelines.GUI_TEXTURED, texture, x0, y0, 0.0F, 0.0F, x1 - x0, y1 - y0, size, size, size, size, -1);
               }
            }
         }
      }
   }

   public static void drawChunkGridIfEnabled(GuiGraphicsExtractor g, FlatMapRenderer.View view) {
      if (VoxyMapSettings.chunkGridEnabled() && 16.0 * view.pixelsPerBlock() >= 6.0) {
         drawChunkGrid(g, view);
      }
   }

   private static void drawChunkGrid(GuiGraphicsExtractor g, FlatMapRenderer.View view) {
      int right = view.left() + view.width();
      int bottom = view.top() + view.height();

      for (int x = (int)Math.floor(view.worldX(view.left()) / 16.0) * 16; view.screenX(x) < right; x += 16) {
         int sx = (int)Math.round(view.screenX(x));
         g.fill(sx, view.top(), sx + 1, bottom, 587202559);
      }

      for (int z = (int)Math.floor(view.worldZ(view.top()) / 16.0) * 16; view.screenY(z) < bottom; z += 16) {
         int sy = (int)Math.round(view.screenY(z));
         g.fill(view.left(), sy, right, sy + 1, 587202559);
      }
   }

   private static void drawSchematics(GuiGraphicsExtractor g, FlatMapRenderer.View view) {
      if (VoxyMapSettings.schematicsEnabled()) {
         for (LitematicaPlusBridge.Placement placement : LitematicaPlusBridge.placements()) {
            if (placement.shown()) {
               int x0 = (int)Math.round(Math.max(view.screenX(placement.minX()), view.left() - 2.0));
               int x1 = (int)Math.round(Math.min(view.screenX(placement.maxX() + 1.0), view.left() + view.width() + 2.0));
               int y0 = (int)Math.round(Math.max(view.screenY(placement.minZ()), view.top() - 2.0));
               int y1 = (int)Math.round(Math.min(view.screenY(placement.maxZ() + 1.0), view.top() + view.height() + 2.0));
               if (x1 > x0 && y1 > y0) {
                  g.outline(x0, y0, x1 - x0, y1 - y0, placement.selected() ? -16718337 : -869283841);
               }
            }
         }
      }
   }

   private static void drawWaypoints(GuiGraphicsExtractor g, Minecraft minecraft, FlatMapRenderer.View view) {
      String worldId = MinimapRenderer.currentWorldId(minecraft);
      if (worldId != null && VoxyMapSettings.waypointsEnabled()) {
         for (WaypointManager.Waypoint waypoint : WaypointManager.visibleForWorld(worldId, WaypointDisplay.Surface.MAP)) {
            double sx = view.screenX(waypoint.x());
            double sy = view.screenY(waypoint.z());
            if (view.contains(sx, sy)) {
               int px = (int)Math.round(sx);
               int py = (int)Math.round(sy);
               WaypointIcons.drawCentered(g, minecraft.font, px, py, 9, waypoint.color(), waypoint.initial());
               int nameWidth = minecraft.font.width(waypoint.name());
               int nameX = px - nameWidth / 2;
               int nameY = py + 7;
               dev.aell.voxymapaddon.client.ui.style.UiStyle st = dev.aell.voxymapaddon.client.ui.style.UiStyles.current();
               if (st.vanilla()) {
                  st.nameplate(g, minecraft.font, waypoint.name(), nameX, nameY, -1, 1.0F);
               } else {
                  g.fill(nameX - 2, nameY - 1, nameX + nameWidth + 2, nameY + 8, -1727854316);
                  g.text(minecraft.font, waypoint.name(), nameX, nameY, -1);
               }
            }
         }
      }
   }

   private static void drawMobs(GuiGraphicsExtractor g, Minecraft minecraft, FlatMapRenderer.View view, Player self) {
      boolean heads = MinimapHeads.shown(minecraft);
      float partial = minecraft.getDeltaTracker().getGameTimeDeltaPartialTick(false);
      java.util.List<MobMarkerCache.MobSnapshot> mobs = MobMarkerCache.snapshot();

      for (RadarCategory category : RadarCategory.MARKER_DRAW_ORDER) {
         if (VoxyMapSettings.radarShows(category)) {
            int radius = category == RadarCategory.ITEMS ? 1 : 2;

            for (MobMarkerCache.MobSnapshot mob : mobs) {
               if (mob.category() == category) {
                  double[] at = mob.positionAt(partial);
                  double sx = view.screenX(at[0]);
                  double sy = view.screenY(at[2]);
                  if (view.contains(sx, sy)) {
                     int px = (int)Math.round(sx);
                     int py = (int)Math.round(sy);
                     int alpha = MinimapRenderer.verticalAlpha(at[1], self.getY());
                     if (heads && mob.face() != null) {
                        MinimapRenderer.drawMobHead(g, mob.face(), px, py, MinimapRenderer.outlineFor(category), alpha);
                     } else {
                        MinimapRenderer.drawDot(g, px, py, radius, MinimapRenderer.scaleAlpha(category.color(), alpha));
                     }
                  }
               }
            }
         }
      }
   }

   private static void drawPlayers(GuiGraphicsExtractor g, Minecraft minecraft, FlatMapRenderer.View view, Player self) {
      if (!ServerRules.radarAllowed() || !VoxyMapSettings.radarShows(RadarCategory.PLAYERS)) {
         return;
      }

      boolean heads = MinimapHeads.shown(minecraft);

      for (Player other : minecraft.level.players()) {
         if (other != self && !VoxyMapSettings.playerHidden(other.getUUID()) && !other.isInvisibleTo(self)) {
            double sx = view.screenX(other.getX());
            double sy = view.screenY(other.getZ());
            if (view.contains(sx, sy)) {
               MinimapRenderer.drawPlayerMarker(
                  g, minecraft, other, (int)Math.round(sx), (int)Math.round(sy), MinimapRenderer.verticalAlpha(other.getY(), self.getY()), heads
               );
            }
         }
      }
   }

   public record View(int left, int top, int width, int height, double centerX, double centerZ, double pixelsPerBlock) {
      public double screenX(double worldX) {
         return this.left + this.width / 2.0 + (worldX - this.centerX) * this.pixelsPerBlock;
      }

      public double screenY(double worldZ) {
         return this.top + this.height / 2.0 + (worldZ - this.centerZ) * this.pixelsPerBlock;
      }

      public double worldX(double screenX) {
         return this.centerX + (screenX - this.left - this.width / 2.0) / this.pixelsPerBlock;
      }

      public double worldZ(double screenY) {
         return this.centerZ + (screenY - this.top - this.height / 2.0) / this.pixelsPerBlock;
      }

      public boolean contains(double x, double y) {
         return x >= this.left && x < this.left + this.width && y >= this.top && y < this.top + this.height;
      }
   }
}
