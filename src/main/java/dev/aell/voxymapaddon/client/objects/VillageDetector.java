package dev.aell.voxymapaddon.client.objects;

import dev.aell.voxymapaddon.client.VoxyMapClient;
import dev.aell.voxymapaddon.client.map.MinimapRenderer;
import dev.aell.voxymapaddon.client.map.VoxyMapSettings;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BellBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BuiltinStructureSets;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureCheckResult;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;

/**
 * Finds villages and puts them on the map as settlements with made-up names.
 *
 * <p>In single player the world's own generator is asked, as {@code /locate} does: every village grid cell around the
 * player and the map view gets one candidate chunk from the seed, and the structure check says (from biomes, without
 * generating anything) whether a village starts there, so villages show up across distant, never-visited terrain too.
 * On a server, where the seed is unknown, a bell in a loaded chunk marks a village instead.
 */
public final class VillageDetector {
   /** Around the player, in blocks. */
   private static final int RADIUS = 4096;
   /** Around the middle of the open map. */
   private static final int VIEW_RADIUS = 2048;
   /** Grid cells checked per server task. */
   private static final int BATCH = 24;
   /** A bell this close to a settlement already on the map belongs to it. */
   private static final double SAME_VILLAGE = 96.0;
   private static final int PERIOD_TICKS = 100;

   private record Found(String worldId, String key, String structure, double x, double y, double z) {
   }

   private static final ConcurrentLinkedQueue<Found> FOUND = new ConcurrentLinkedQueue<>();
   /** Grid cells already checked, per world (cell x, z packed). Server thread only. */
   private static final Map<String, Set<Long>> CHECKED = new HashMap<>();
   private static volatile boolean busy;
   private static volatile double viewX = Double.NaN;
   private static volatile double viewZ = Double.NaN;
   private static int ticks;

   private VillageDetector() {
   }

   public static void init() {
      ClientTickEvents.END_CLIENT_TICK.register(VillageDetector::tick);
      ClientChunkEvents.CHUNK_LOAD.register((level, chunk) -> {
         Minecraft minecraft = Minecraft.getInstance();
         if (!minecraft.hasSingleplayerServer() && VoxyMapSettings.detectVillages()) {
            for (BlockEntity entity : chunk.getBlockEntities().values()) {
               if (entity instanceof BellBlockEntity) {
                  String worldId = MinimapRenderer.currentWorldId(minecraft);
                  BlockPos pos = entity.getBlockPos();
                  if (worldId != null) {
                     FOUND.add(new Found(worldId, "bell@" + pos.getX() + "," + pos.getZ(), "bell", pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5));
                  }
               }
            }
         }
      });
   }

   /** The open map looks here: villages around it are found too. */
   public static void lookAt(double x, double z) {
      viewX = x;
      viewZ = z;
   }

   private static void tick(Minecraft minecraft) {
      drain(minecraft);
      if (++ticks % PERIOD_TICKS != 0 || minecraft.level == null || minecraft.player == null || !VoxyMapSettings.detectVillages()) {
         return;
      }
      IntegratedServer server = minecraft.getSingleplayerServer();
      String worldId = MinimapRenderer.currentWorldId(minecraft);
      if (server == null || worldId == null || busy) {
         return;
      }
      ServerLevel level = server.getLevel(minecraft.level.dimension());
      if (level == null) {
         return;
      }
      List<double[]> centres = new ArrayList<>();
      centres.add(new double[]{minecraft.player.getX(), minecraft.player.getZ(), RADIUS});
      if (!Double.isNaN(viewX)) {
         centres.add(new double[]{viewX, viewZ, VIEW_RADIUS});
      }
      busy = true;
      server.execute(() -> scan(server, level, worldId, centres));
   }

   /** Server thread: walks the village grid cells in range nearest first, a batch per task. */
   private static void scan(IntegratedServer server, ServerLevel level, String worldId, List<double[]> centres) {
      try {
         StructureSet set = level.registryAccess().lookupOrThrow(Registries.STRUCTURE_SET).get(BuiltinStructureSets.VILLAGES)
            .map(Holder::value).orElse(null);
         if (set == null || !(set.placement() instanceof RandomSpreadStructurePlacement placement)) {
            busy = false;
            return;
         }
         ChunkGeneratorStructureState state = level.getChunkSource().getGeneratorState();
         long seed = state.getLevelSeed();
         int spacing = placement.spacing();
         Set<Long> checked = CHECKED.computeIfAbsent(worldId, k -> new HashSet<>());
         List<long[]> todo = new ArrayList<>();
         for (double[] centre : centres) {
            int cellBlocks = spacing * 16;
            int r = (int)Math.ceil(centre[2] / cellBlocks);
            int cx = Math.floorDiv((int)centre[0], cellBlocks);
            int cz = Math.floorDiv((int)centre[1], cellBlocks);
            for (int dx = -r; dx <= r; dx++) {
               for (int dz = -r; dz <= r; dz++) {
                  long cell = ChunkPos.pack(cx + dx, cz + dz);
                  if (!checked.contains(cell) && dx * dx + dz * dz <= r * r + 1) {
                     todo.add(new long[]{cell, dx * dx + dz * dz});
                  }
               }
            }
         }
         todo.sort((a, b) -> Long.compare(a[1], b[1]));
         int done = 0;
         for (long[] item : todo) {
            if (done++ >= BATCH) {
               break;
            }
            long cell = item[0];
            if (!checked.add(cell)) {
               continue;
            }
            int cellX = ChunkPos.getX(cell);
            int cellZ = ChunkPos.getZ(cell);
            ChunkPos chunk = placement.getPotentialStructureChunk(seed, cellX * spacing, cellZ * spacing);
            if (!placement.isStructureChunk(state, chunk.x(), chunk.z())) {
               continue;
            }
            for (StructureSet.StructureSelectionEntry entry : set.structures()) {
               Structure structure = entry.structure().value();
               StructureCheckResult result = level.structureManager().checkStructurePresence(chunk, structure, placement, false);
               // CHUNK_LOAD_NEEDED: not generated yet, but the biomes allow a village to start here (what /locate goes by)
               if (result == StructureCheckResult.START_PRESENT || result == StructureCheckResult.CHUNK_LOAD_NEEDED) {
                  BlockPos at = placement.getLocatePos(chunk);
                  ChunkGenerator generator = level.getChunkSource().getGenerator();
                  int y = generator.getFirstOccupiedHeight(at.getX(), at.getZ(), Heightmap.Types.WORLD_SURFACE_WG, level,
                     level.getChunkSource().randomState());
                  String name = entry.structure().unwrapKey().map(k -> k.identifier().toString()).orElse("village");
                  FOUND.add(new Found(worldId, "village@" + chunk.x() + "," + chunk.z(), name, at.getX() + 0.5, y, at.getZ() + 0.5));
                  break;
               }
            }
         }
         if (done > BATCH) {
            // more cells left: carry on next server tick, never a long stall
            server.execute(() -> scan(server, level, worldId, centres));
            return;
         }
      } catch (RuntimeException e) {
         VoxyMapClient.LOGGER.warn("[VoxyMap] Village search failed", e);
      }
      busy = false;
   }

   /** Client thread: found villages become map objects. */
   private static void drain(Minecraft minecraft) {
      for (Found found; (found = FOUND.poll()) != null; ) {
         if (MapObjectStore.known(found.worldId(), found.key()) || nearSettlement(found)) {
            continue;
         }
         Set<String> taken = new HashSet<>();
         for (MapObject object : MapObjectStore.forWorld(found.worldId())) {
            if (object.name != null) {
               taken.add(object.name.trim().toLowerCase(Locale.ROOT));
            }
         }
         String name = PlaceNames.generate(taken);
         if (name == null) {
            continue;
         }
         MapObject values = new MapObject();
         values.type = MapObjectType.SETTLEMENT.name();
         values.size = ObjectSize.VILLAGE.name();
         values.name = name;
         values.x = found.x();
         values.y = found.y();
         values.z = found.z();
         values.auto = true;
         values.key = found.key();
         values.source = found.structure();
         MapObjectStore.add(found.worldId(), values);
      }
   }

   private static boolean nearSettlement(Found found) {
      for (MapObject object : MapObjectStore.forWorld(found.worldId())) {
         if (object.kind() == MapObjectType.SETTLEMENT && Math.hypot(object.x - found.x(), object.z - found.z()) < SAME_VILLAGE) {
            return true;
         }
      }
      return false;
   }
}
