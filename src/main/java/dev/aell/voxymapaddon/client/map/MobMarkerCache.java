package dev.aell.voxymapaddon.client.map;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enemy;

public final class MobMarkerCache {
   private static final int MAX_MARKERS = 150;
   private static final double MAX_RANGE_BLOCKS = 128.0;
   private static List<MobMarkerCache.MobSnapshot> snapshot = List.of();
   /** Голова моба меняется редко (окрас, детёныш): пересчёт раз в 2 с, пока текстура не готова — раз в 0,5 с. */
   private static final int FACE_REFRESH_TICKS = 40;
   private static final int FACE_RETRY_TICKS = 10;
   private static final Map<Mob, MobMarkerCache.CachedFace> FACES = new WeakHashMap<>();
   private static final List<double[]> FOOTSTEPS = new ArrayList<>();
   /** Время жизни следа шагов до полного исчезновения (мс). */
   public static final long FOOTSTEP_LIFETIME_MS = 75_000L;
   private static String footstepDimension;
   private static long ticks;

   private MobMarkerCache() {
   }

   public static List<double[]> footsteps() {
      return FOOTSTEPS;
   }

   private static void recordFootstep(Minecraft minecraft) {
      if (minecraft == null || minecraft.level == null || minecraft.player == null) {
         return;
      }

      long now = System.currentTimeMillis();
      String dim = minecraft.level.dimension().identifier().toString();
      long lifetime = VoxyMapSettings.footstepFadeSpeed().lifetimeMs();
      if (!dim.equals(footstepDimension)) {
         footstepDimension = dim;
         FOOTSTEPS.clear();
      } else {
         FOOTSTEPS.removeIf(step -> step.length >= 4 && now - (long)step[3] >= lifetime);
      }

      double x = minecraft.player.getX();
      double y = minecraft.player.getY();
      double z = minecraft.player.getZ();
      if (!FOOTSTEPS.isEmpty()) {
         double[] last = FOOTSTEPS.getLast();
         double dx = x - last[0];
         double dy = y - last[1];
         double dz = z - last[2];
         if (dx * dx + dy * dy * 0.25 + dz * dz < 6.25) {
            return;
         }
      }

      if (FOOTSTEPS.size() >= 512) {
         FOOTSTEPS.removeFirst();
      }

      FOOTSTEPS.add(new double[]{x, y, z, (double)now});
   }

   public static void tick(Minecraft minecraft) {
      ticks++;
      recordFootstep(minecraft);
      MobHeadIcons.tick(minecraft);
      boolean mapOpen = minecraft != null
         && (VoxyMapCameraController.isActive()
            || minecraft.gui.screen() instanceof dev.aell.voxymapaddon.client.gui.MapScreen
            || minecraft.gui.screen() instanceof dev.aell.voxymapaddon.client.gui.WindowMapScreen);
      if (minecraft != null && minecraft.level != null && minecraft.player != null && (VoxyMapSettings.minimapEnabled() || mapOpen)) {
         Set<RadarCategory> shown = VoxyMapSettings.radarCategories();
         // сервер мог запретить радар (честная игра)
         if (!ServerRules.radarAllowed() || !shown.contains(RadarCategory.ITEMS) && !VoxyMapSettings.mobsEnabled()) {
            snapshot = List.of();
         } else {
            double px = minecraft.player.getX();
            double pz = minecraft.player.getZ();
            List<MobMarkerCache.MobSnapshot> candidates = new ArrayList<>();
            Map<MobMarkerCache.MobSnapshot, Mob> sources = new IdentityHashMap<>();

            for (Entity entity : minecraft.level.entitiesForRendering()) {
               RadarCategory category = categoryOf(entity);
               // невидимых (зелье, ванишер) на радаре не показываем
               if (category != null && shown.contains(category) && !entity.isInvisibleTo(minecraft.player)) {
                  MobMarkerCache.MobSnapshot candidate = new MobMarkerCache.MobSnapshot(entity.getX(), entity.getY(), entity.getZ(), category, null, entity);
                  candidates.add(candidate);
                  if (entity instanceof Mob mob) {
                     sources.put(candidate, mob);
                  }
               }
            }

            List<MobMarkerCache.MobSnapshot> kept = filterAndCap(candidates, px, pz, mapOpen ? 512.0 : MAX_RANGE_BLOCKS, mapOpen ? 500 : MAX_MARKERS);
            snapshot = MinimapHeads.shown(minecraft) ? withFaces(minecraft, kept, sources) : kept;
         }
      } else {
         snapshot = List.of();
      }
   }

   private static List<MobMarkerCache.MobSnapshot> withFaces(
      Minecraft minecraft, List<MobMarkerCache.MobSnapshot> mobs, Map<MobMarkerCache.MobSnapshot, Mob> sources
   ) {
      List<MobMarkerCache.MobSnapshot> result = new ArrayList<>(mobs.size());

      for (MobMarkerCache.MobSnapshot mob : mobs) {
         Mob source = sources.get(mob);
         MobHeadIcons.Face face = null;
         if (source != null) {
            MobMarkerCache.CachedFace cached = FACES.get(source);
            if (cached == null || ticks - cached.at() >= (cached.face() == null ? FACE_RETRY_TICKS : FACE_REFRESH_TICKS)) {
               cached = new MobMarkerCache.CachedFace(MobHeadIcons.faceOf(minecraft, source), ticks);
               FACES.put(source, cached);
            }

            face = cached.face();
         }

         result.add(new MobMarkerCache.MobSnapshot(mob.x(), mob.y(), mob.z(), mob.category(), face, mob.source()));
      }

      return List.copyOf(result);
   }

   public static RadarCategory categoryOf(Entity entity) {
      if (entity instanceof ItemEntity) {
         return RadarCategory.ITEMS;
      } else if (!(entity instanceof Mob)) {
         return null;
      } else if (entity instanceof TamableAnimal tamable && tamable.isTame()) {
         return RadarCategory.PASSIVE;
      } else if (entity instanceof NeutralMob) {
         return RadarCategory.NEUTRAL;
      } else {
         return entity instanceof Enemy ? RadarCategory.HOSTILE : RadarCategory.PASSIVE;
      }
   }

   static List<MobMarkerCache.MobSnapshot> filterAndCap(
      List<MobMarkerCache.MobSnapshot> candidates, double px, double pz, double maxRangeBlocks, int maxMarkers
   ) {
      double maxDistSq = maxRangeBlocks * maxRangeBlocks;
      List<MobMarkerCache.MobSnapshot> found = new ArrayList<>();

      for (MobMarkerCache.MobSnapshot mob : candidates) {
         if (horizontalDistanceSq(mob, px, pz) <= maxDistSq) {
            found.add(mob);
         }
      }

      if (found.size() > maxMarkers) {
         found.sort(Comparator.comparingDouble(m -> horizontalDistanceSq(m, px, pz)));
         found = new ArrayList<>(found.subList(0, maxMarkers));
      }

      return List.copyOf(found);
   }

   private static double horizontalDistanceSq(MobMarkerCache.MobSnapshot mob, double px, double pz) {
      double dx = mob.x() - px;
      double dz = mob.z() - pz;
      return dx * dx + dz * dz;
   }

   public static List<MobMarkerCache.MobSnapshot> snapshot() {
      return snapshot;
   }

   /** source — сам объект мира: между тиками его положение берётся по интерполяции, чтобы метка шла плавно. */
   public record MobSnapshot(double x, double y, double z, RadarCategory category, MobHeadIcons.Face face, Entity source) {
      public MobSnapshot(double x, double y, double z, RadarCategory category) {
         this(x, y, z, category, null, null);
      }

      public double[] positionAt(float partialTick) {
         if (this.source != null && !this.source.isRemoved()) {
            return new double[]{
               net.minecraft.util.Mth.lerp((double)partialTick, this.source.xo, this.source.getX()),
               net.minecraft.util.Mth.lerp((double)partialTick, this.source.yo, this.source.getY()),
               net.minecraft.util.Mth.lerp((double)partialTick, this.source.zo, this.source.getZ())
            };
         }

         return new double[]{this.x, this.y, this.z};
      }
   }

   private record CachedFace(MobHeadIcons.Face face, long at) {
   }
}
