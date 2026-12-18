package dev.aell.voxymapaddon.client.map;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.aell.voxymapaddon.client.VoxyMapClient;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Голограммы разметки карт в мире: полупрозрачный «призрачный» блок поверх блока, на котором стоит угловая метка (как
 * блоки схемы в Litematica). Форма — по самому блоку (ковёр — плоская пластинка), цвет — золото с лёгким мерцанием.
 * Высота берётся из загруженного мира (верхний блок столбца), без чанка — по высоте метки.
 */
public final class MapMarkRenderer {
   private static final double MAX_DISTANCE_SQ = 256.0 * 256.0;
   private static final double INFLATE = 0.004;
   private static boolean warnedOnce;
   /** Для самотеста: сколько голограмм отдано в последнем кадре и почему кадр пропущен. */
   public static volatile int lastDrawn;
   public static volatile String lastSkip = "";

   private MapMarkRenderer() {
   }

   public static void register() {
      // как крышка слоёв (MapLayers.renderCap): геометрия, отданная позже сбора, уже не рисуется
      LevelRenderEvents.COLLECT_SUBMITS.register(MapMarkRenderer::render);
   }

   private static void render(LevelSubmitContext context) {
      try {
         renderMarks(context);
      } catch (RuntimeException e) {
         if (!warnedOnce) {
            warnedOnce = true;
            VoxyMapClient.LOGGER.warn("[VoxyMap] Failed to render map mark holograms", e);
         }
      }
   }

   private static void renderMarks(LevelSubmitContext context) {
      Minecraft mc = Minecraft.getInstance();
      ClientLevel level = mc.level;
      lastDrawn = 0;
      if (level == null || mc.player == null || !VoxyMapSettings.waypointsEnabled() || !VoxyMapSettings.mapMarkHolograms()
         || VoxyMapCameraController.isActive()) {
         lastSkip = "state camera=" + VoxyMapCameraController.isActive() + " wp=" + VoxyMapSettings.waypointsEnabled();
         return;
      }

      dev.aell.voxymapaddon.client.bobby.WorldId identifier = dev.aell.voxymapaddon.client.bobby.WorldId.of(level);
      String worldId = identifier == null ? null : identifier.getWorldId();
      List<MapMarks.Group> groups = MapMarks.forWorld(worldId);
      if (groups.isEmpty()) {
         lastSkip = "no groups for " + worldId;
         return;
      }

      Map<String, WaypointManager.Waypoint> byId = new HashMap<>();
      for (WaypointManager.Waypoint w : WaypointManager.forWorld(worldId)) {
         byId.put(w.id(), w);
      }

      Vec3 cam = mc.gameRenderer.mainCamera().position();
      PoseStack poseStack = context.poseStack();
      int fill = MapMarks.tint(0.30F + 0.12F * MapMarks.pulse());
      int top = MapMarks.tint(0.55F);
      for (MapMarks.Group group : groups) {
         for (String id : group.waypointIds) {
            WaypointManager.Waypoint w = byId.get(id);
            if (w == null || !WaypointPrefs.shownOn(id, WaypointDisplay.Surface.WORLD)) {
               continue;
            }

            int bx = (int)Math.floor(w.x());
            int bz = (int)Math.floor(w.z());
            double dx = bx + 0.5 - cam.x;
            double dz = bz + 0.5 - cam.z;
            if (dx * dx + dz * dz > MAX_DISTANCE_SQ) {
               continue;
            }

            AABB box = blockBox(level, bx, bz, (int)Math.floor(w.y()) - 1).inflate(INFLATE).move(-cam.x, -cam.y, -cam.z);
            context.submitNodeCollector().submitCustomGeometry(poseStack, RenderTypes.textPolygonOffset(white()), (pose, vc) -> cube(vc, pose, box, fill, top));
            lastDrawn++;
            lastSkip = "box " + box;
         }
      }
   }

   private static net.minecraft.resources.Identifier whiteId;

   /**
    * Белая текстура 1×1: голограмма рисуется типом надписей (полупрозрачный, со сдвигом глубины к камере — грань не
    * «дерётся» с гранью настоящего блока), цвет — в вершинах. debugQuads в этом проходе игра не выводит.
    */
   private static net.minecraft.resources.Identifier white() {
      if (whiteId == null) {
         dev.aell.voxymapaddon.client.compat.DynamicTexture texture = new dev.aell.voxymapaddon.client.compat.DynamicTexture(() -> "VoxyMap white", 1, 1, false);
         texture.getPixels().setPixelABGR(0, 0, 0xFFFFFFFF);
         texture.upload();
         whiteId = net.minecraft.resources.Identifier.fromNamespaceAndPath("voxymapaddon", "mapmarks/white");
         dev.aell.voxymapaddon.client.compat.DynamicTexture.register(whiteId, texture);
      }

      return whiteId;
   }

   /** Рамка блока под меткой: верхний непустой блок столбца в загруженном мире, иначе блок под высотой метки. */
   private static AABB blockBox(ClientLevel level, int x, int z, int fallbackY) {
      int y = fallbackY;
      if (level.hasChunk(x >> 4, z >> 4)) {
         // карта высот клиента бывает выше настоящего верха (сверху воздух) — спускаемся до первого непустого блока
         y = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
         int floor = Math.max(level.getMinY(), y - 64);
         while (y > floor && level.getBlockState(new BlockPos(x, y, z)).isAir()) {
            y--;
         }
      }

      BlockPos pos = new BlockPos(x, y, z);
      BlockState state = level.getBlockState(pos);
      VoxelShape shape = state.isAir() ? null : state.getShape(level, pos);
      if (shape == null || shape.isEmpty()) {
         return new AABB(pos);
      }

      return shape.bounds().move(pos);
   }

   /** Шесть граней коробки; верхняя ярче — так голограмма читается сверху, откуда на мап-арт и смотрят. */
   private static void cube(VertexConsumer vc, PoseStack.Pose pose, AABB b, int side, int top) {
      float x0 = (float)b.minX;
      float y0 = (float)b.minY;
      float z0 = (float)b.minZ;
      float x1 = (float)b.maxX;
      float y1 = (float)b.maxY;
      float z1 = (float)b.maxZ;
      quad(vc, pose, top, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0);
      quad(vc, pose, side, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1);
      quad(vc, pose, side, x0, y0, z0, x0, y1, z0, x1, y1, z0, x1, y0, z0);
      quad(vc, pose, side, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1);
      quad(vc, pose, side, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0);
      quad(vc, pose, side, x1, y0, z0, x1, y1, z0, x1, y1, z1, x1, y0, z1);
   }

   private static void quad(
      VertexConsumer vc, PoseStack.Pose pose, int color,
      float ax, float ay, float az, float bx, float by, float bz, float cx, float cy, float cz, float dx, float dy, float dz
   ) {
      // обе стороны: грань видна и снаружи, и изнутри (камера в голограмме)
      vertex(vc, pose, ax, ay, az, color);
      vertex(vc, pose, bx, by, bz, color);
      vertex(vc, pose, cx, cy, cz, color);
      vertex(vc, pose, dx, dy, dz, color);
      vertex(vc, pose, dx, dy, dz, color);
      vertex(vc, pose, cx, cy, cz, color);
      vertex(vc, pose, bx, by, bz, color);
      vertex(vc, pose, ax, ay, az, color);
   }

   private static void vertex(VertexConsumer vc, PoseStack.Pose pose, float x, float y, float z, int color) {
      vc.addVertex(pose, x, y, z).setColor(color).setUv(0.5F, 0.5F).setLight(net.minecraft.util.LightCoordsUtil.FULL_BRIGHT);
   }
}
