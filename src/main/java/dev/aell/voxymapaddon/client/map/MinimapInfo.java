package dev.aell.voxymapaddon.client.map;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;

public final class MinimapInfo {
   static final double NETHER_SCALE = 8.0;
   static final long TICKS_PER_DAY = 24000L;
   private static final int PRIMARY_COLOR = dev.aell.voxymapaddon.client.ui.Ui.TEXT;
   private static final int SECONDARY_COLOR = dev.aell.voxymapaddon.client.ui.Ui.TEXT_2;
   private static final int DARK_COLOR = dev.aell.voxymapaddon.client.ui.Ui.DANGER;
   private static Level cachedLevel;
   private static long cachedTick = Long.MIN_VALUE;
   private static BlockPos cachedPos;
   private static Direction cachedFacing;
   private static Set<MinimapInfoLine> cachedShown;
   private static String cachedLanguage;
   private static List<MinimapInfo.Line> cachedLines = List.of();

   static void forgetLevel() {
      cachedLevel = null;
   }

   private MinimapInfo() {
   }

   public static List<MinimapInfo.Line> lines(Minecraft minecraft) {
      Level level = minecraft.level;
      Player player = minecraft.player;
      if (level != null && player != null) {
         Set<MinimapInfoLine> shown = VoxyMapSettings.infoLines();
         BlockPos pos = player.blockPosition();
         Direction facing = Direction.fromYRot(player.getYRot());
         long tick = level.getGameTime();
         String language = minecraft.getLanguageManager().getSelected();
         if (level == cachedLevel
            && tick == cachedTick
            && pos.equals(cachedPos)
            && facing == cachedFacing
            && shown.equals(cachedShown)
            && language.equals(cachedLanguage)) {
            return cachedLines;
         } else {
            cachedLevel = level;
            cachedTick = tick;
            cachedPos = pos;
            cachedFacing = facing;
            cachedShown = shown;
            cachedLanguage = language;
            cachedLines = build(level, player, pos, facing, shown);
            return cachedLines;
         }
      } else {
         return List.of();
      }
   }

   private static List<MinimapInfo.Line> build(Level level, Player player, BlockPos pos, Direction facing, Set<MinimapInfoLine> shown) {
      List<MinimapInfo.Line> lines = new ArrayList<>();

      for (MinimapInfoLine line : shown) {
         MinimapInfo.Line built = switch (line) {
            case COORDINATES -> new MinimapInfo.Line(pos.getX() + " · " + pos.getY() + " · " + pos.getZ(), PRIMARY_COLOR);
            case NETHER_COORDINATES -> counterpartLine(level, player);
            case BIOME -> biomeLine(level, pos);
            case LIGHT -> lightLine(level, pos);
            case TIME -> timeLine(level);
            case CHUNK -> new MinimapInfo.Line(
               Component.translatable("overlay.voxymapaddon.info.chunk", new Object[]{pos.getX() >> 4, pos.getZ() >> 4, pos.getX() & 15, pos.getZ() & 15})
                  .getString(),
               SECONDARY_COLOR
            );
            case FACING -> new MinimapInfo.Line(
               Component.translatable(
                     "overlay.voxymapaddon.info.facing",
                     new Object[]{Component.translatable("overlay.voxymapaddon.info.dir." + facing.getName()), axisLabel(facing), bearing(player.getYRot())}
                  )
                  .getString(),
               SECONDARY_COLOR
            );
         };
         if (built != null) {
            lines.add(built);
         }
      }

      return List.copyOf(lines);
   }

   private static MinimapInfo.Line counterpartLine(Level level, Player player) {
      if (level.dimension().equals(Level.NETHER)) {
         return new MinimapInfo.Line(
            Component.translatable("overlay.voxymapaddon.info.overworld", new Object[]{scaled(player.getX(), 8.0), scaled(player.getZ(), 8.0)}).getString(),
            SECONDARY_COLOR
         );
      } else {
         return level.dimension().equals(Level.OVERWORLD)
            ? new MinimapInfo.Line(
               Component.translatable("overlay.voxymapaddon.info.nether", new Object[]{scaled(player.getX(), 0.125), scaled(player.getZ(), 0.125)}).getString(),
               SECONDARY_COLOR
            )
            : null;
      }
   }

   private static MinimapInfo.Line biomeLine(Level level, BlockPos pos) {
      return level.getBiome(pos)
         .unwrapKey()
         .map(key -> new MinimapInfo.Line(Component.translatable(key.identifier().toLanguageKey("biome")).getString(), SECONDARY_COLOR))
         .orElse(null);
   }

   private static MinimapInfo.Line lightLine(Level level, BlockPos pos) {
      int block = level.getBrightness(LightLayer.BLOCK, pos);
      int sky = level.getBrightness(LightLayer.SKY, pos);
      return new MinimapInfo.Line(Component.translatable("overlay.voxymapaddon.info.light", new Object[]{block, sky}).getString(), block == 0 ? DARK_COLOR : SECONDARY_COLOR);
   }

   private static MinimapInfo.Line timeLine(Level level) {
      long ticks = level.getOverworldClockTime();
      return new MinimapInfo.Line(Component.translatable("overlay.voxymapaddon.info.time", new Object[]{dayOf(ticks), clockOf(ticks)}).getString(), SECONDARY_COLOR);
   }

   static int scaled(double coordinate, double factor) {
      return (int)Math.floor(coordinate * factor);
   }

   static long dayOf(long ticks) {
      return Math.floorDiv(ticks + 6000L, 24000L) + 1L;
   }

   static String clockOf(long ticks) {
      long dayTicks = Math.floorMod(ticks + 6000L, 24000L);
      long minutes = dayTicks * 1440L / 24000L;
      return String.format(Locale.ROOT, "%02d:%02d", minutes / 60L, minutes % 60L);
   }

   static int bearing(float yawDegrees) {
      return (int)Math.floorMod(Math.round(yawDegrees) + 180L, 360L);
   }

   static String axisLabel(Direction facing) {
      return switch (facing) {
         case NORTH -> "-Z";
         case SOUTH -> "+Z";
         case EAST -> "+X";
         case WEST -> "-X";
         case UP -> "+Y";
         case DOWN -> "-Y";
         default -> throw new MatchException(null, null);
      };
   }

   public record Line(String text, int color) {
   }
}
