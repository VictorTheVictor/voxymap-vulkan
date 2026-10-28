package dev.aell.voxymapaddon.client.map;

import dev.aell.voxymapaddon.client.VoxyMapClient;
import dev.aell.voxymapaddon.client.bobby.BobbySource;
import dev.aell.voxymapaddon.client.bobby.WorldKey;
import net.minecraft.nbt.CompoundTag;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.PriorityBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;

/**
 * Движок 2D-карты.
 * <ul>
 * <li>Основа — регион 512×512 блоков, посчитанный целиком (1 пиксель = 1 блок) прямо из файла кэша Bobby r.X.Z.mca;
 * чанки, загруженные клиентом сейчас, берутся живыми (они свежее файла). Цвет — {@link TerrainTone} (схема Xaero).</li>
 * <li>Из него сразу строятся уменьшенные копии (усреднение 2×2, как мипмапы): уровни 1 и 2. Уровни 3…7 —
 * плитки обзора, собранные из четырёх плиток уровнем ниже.</li>
 * <li>Всё сохраняется на диск ({@link Map2dStore}): при открытии карты плитки читаются готовыми, пересчитывается только
 * регион, чей файл Bobby стал новее кэша.</li>
 * <li>Изменения в загруженных чанках (блок, свет, пришедший чанк) дорисовываются по одному чанку поверх региона.</li>
 * <li>Фоном, пока идёт игра, в один поток досчитываются все регионы кэша Bobby — ближние к игроку первыми.</li>
 * <li>Срез слоёв (вариант = высота среза) считается так же, но только в памяти.</li>
 * </ul>
 * Плитка (lvl, tx, tz) — 128×128 точек, одна точка = 2^lvl блоков. Плитки уровней 0…2 лежат внутри региона
 * (tx &gt;&gt; (2 - lvl), tz &gt;&gt; (2 - lvl)).
 */
public final class Map2dEngine {
   static final int W = 128;
   static final int MAX_LEVEL = 7;
   static final int REGION = Map2dStore.REGION;
   /** Вариант «поверхность»; любой другой вариант — высота среза слоёв. */
   public static final int SURFACE = Integer.MIN_VALUE;
   /** Пещерный режим (полы пещер под срезом) кодируется как CAVE_BASE + высота среза. */
   private static final int CAVE_BASE = 1 << 24;
   /** Крышка среза для 3D (только блоки ровно на высоте среза, остальное прозрачно): CAP_BASE + высота среза. */
   private static final int CAP_BASE = 1 << 26;
   private static final int FORMAT = 3;
   private static final int THREADS = Math.max(4, Math.min(8, Runtime.getRuntime().availableProcessors() - 1));
   private static final long MEMORY_BUDGET = 256L << 20;
   private static final long PARSED_BUDGET = 192L << 20;
   private static final long FLUSH_NANOS = 8_000_000_000L;
   private static final long RESCAN_NANOS = 20_000_000_000L;
   private static final long SETTLE_NANOS = 1_000_000_000L;
   private static final double PRIO_PATCH = 5.0E7;
   private static final double PRIO_STALE = 2.0E8;
   private static final double PRIO_PREBUILD = 1.0E9;

   private static Map2dEngine current;
   /** Карта другого измерения или мира сервера, открытая на большой карте (только кэш Bobby, без живых чанков). */
   private static Map2dEngine viewed;
   private static boolean mapOpen;

   /** Готовая плитка (pixels == null — данных пока нет) или пометка «устарела» (invalidate). */
   record Ready(int lvl, int tx, int tz, int variant, int[] pixels, boolean invalidate) {
   }

   private record RegionKey(int rx, int rz, int variant) {
   }

   /** Работа «посчитать регион с шагом колонок step» (1 — полностью; 2 и 4 — только уменьшенные уровни). */
   private record JobKey(int rx, int rz, int variant, int step) {
   }

   private record LevelKey(int lvl, int x, int z, int variant) {
   }

   /** Регион в памяти: уровни 0…2 и высоты (только у уровня 0). */
   private static final class RegionData {
      final int[] l0;
      final int[] l1;
      final int[] l2;
      final short[] tops;
      /** Крышка среза: блок ровно на высоте среза и его окраска по биому (только в памяти, для «честных» блоков в 3D). */
      net.minecraft.world.level.block.state.BlockState[] capStates;
      int[] capTints;

      RegionData(int[] l0, int[] l1, int[] l2, short[] tops) {
         this.l0 = l0;
         this.l1 = l1;
         this.l2 = l2;
         this.tops = tops;
      }

      /** Уровень 0…2 или null, если регион посчитан грубее (срез слоёв на отдалении). */
      int[] level(int lvl) {
         return lvl == 0 ? this.l0 : lvl == 1 ? this.l1 : this.l2;
      }

      /** Самый подробный посчитанный уровень. */
      int finest() {
         return this.l0 != null ? 0 : this.l1 != null ? 1 : 2;
      }
   }

   private abstract static class Job implements Runnable, Comparable<Job> {
      private static final AtomicLong SEQ = new AtomicLong();
      final double priority;
      final boolean background;
      final long seq = SEQ.incrementAndGet();

      Job(double priority, boolean background) {
         this.priority = priority;
         this.background = background;
      }

      @Override
      public int compareTo(Job o) {
         int c = Double.compare(this.priority, o.priority);
         return c != 0 ? c : Long.compare(this.seq, o.seq);
      }
   }

   final ClientLevel level;
   /** Чей кэш Bobby показывается и какое это измерение (у карты другого измерения — не текущее). */
   final WorldKey key;
   final MapDim dim;
   /** Текущее измерение игрока: дорисовка по загруженным чанкам, прогрев вокруг игрока. */
   private final boolean live;
   private final Minecraft mc;
   private final Map2dStore store;
   /** Кэш срезов слоёв, пещер и крышки на диске — у каждого варианта своя папка (повторный просмотр без пересчёта). */
   private final Map<Integer, Map2dStore> variantStores = new ConcurrentHashMap<>();
   private final int storeSignature;
   private final BobbySource source;
   private final ShadeEnv baseEnv;
   private final boolean ceiling;
   private final Holder<Biome> fallbackBiome;
   private final ThreadPoolExecutor pool;
   /** Фон (досчёт кэша, дорисовка при закрытой карте) — свой единственный поток, чтобы не мешать игре и видимым плиткам. */
   private final ThreadPoolExecutor background;
   private final ThreadLocal<TerrainTone> writers = ThreadLocal.withInitial(TerrainTone::new);
   private final Map<String, Holder<Biome>> biomeCache = new ConcurrentHashMap<>();
   private final ConcurrentLinkedQueue<Ready> ready = new ConcurrentLinkedQueue<>();
   private final ConcurrentLinkedQueue<long[]> regionNeeds = new ConcurrentLinkedQueue<>();
   private final Map<LevelKey, Boolean> tileInflight = new ConcurrentHashMap<>();
   /** Лучший (наименьший) приоритет, с которым регион уже стоит в очереди; фон — Double.MAX_VALUE. */
   private final Map<JobKey, Double> regionInflight = new ConcurrentHashMap<>();
   /** Когда регион посчитан в последний раз (nanoTime): повторная работа, поставленная раньше, пропускается. */
   private final Map<JobKey, Long> computedAt = new ConcurrentHashMap<>();
   private final Map<Long, Long> knownStamps = new ConcurrentHashMap<>();
   private final Map<Long, Object> regionLocks = new ConcurrentHashMap<>();
   private final Map<LevelKey, Integer> overviewGen = new ConcurrentHashMap<>();
   private final Map<Long, Boolean> dirtyRegions = new ConcurrentHashMap<>();
   private final Long2LongOpenHashMap dirtyChunks = new Long2LongOpenHashMap();
   private final Map2dTiles tiles = new Map2dTiles(this);
   private final LinkedHashMap<RegionKey, RegionData> regionCache = new LinkedHashMap<>(64, 0.75F, true);
   private final LinkedHashMap<LevelKey, int[]> overviewCache = new LinkedHashMap<>(256, 0.75F, true);
   private final LinkedHashMap<Long, Map2dChunks.Chunk[]> parsedCache = new LinkedHashMap<>(16, 0.75F, true);
   private long cacheBytes;
   private long parsedBytes;
   private volatile int wantedVariant = SURFACE;
   private volatile boolean closed;
   private long lastFlush = System.nanoTime();
   private long lastRescan;
   private boolean rescanning;
   private long lastLayerUse;
   private final long createdAt = System.nanoTime();
   private boolean prewarmed;
   private int computedRegions;
   private final java.util.concurrent.atomic.AtomicInteger dbgRequests = new java.util.concurrent.atomic.AtomicInteger();
   private final java.util.concurrent.atomic.AtomicInteger dbgNull = new java.util.concurrent.atomic.AtomicInteger();
   private final java.util.concurrent.atomic.AtomicInteger dbgPixels = new java.util.concurrent.atomic.AtomicInteger();
   private final java.util.concurrent.atomic.AtomicInteger dbgFgRegions = new java.util.concurrent.atomic.AtomicInteger();
   private final java.util.concurrent.atomic.AtomicInteger dbgEmit = new java.util.concurrent.atomic.AtomicInteger();
   private long computeNanos;

   private Map2dEngine(Minecraft mc, ClientLevel level, WorldKey key, MapDim dim, boolean live) {
      this.mc = mc;
      this.level = level;
      this.key = key;
      this.dim = dim;
      this.live = live;
      this.ceiling = dim.ceiling();
      Path gameDir = mc.gameDirectory.toPath();
      this.source = BobbySource.locateForMap(gameDir, key);
      this.storeSignature = signature(mc);
      this.store = new Map2dStore(key.cacheDir(gameDir.resolve("voxymapaddon").resolve("map2d")), this.storeSignature);
      ShadeEnv env = TerrainTone.environment(level, dim, TerrainTone.NO_CAVE);
      this.baseEnv = env.sliced(TerrainTone.NO_CAVE, 30, false, false);
      var registry = level.registryAccess().lookupOrThrow(Registries.BIOME);
      this.fallbackBiome = registry.get(Biomes.PLAINS).<Holder<Biome>>map(h -> h).orElseGet(() -> registry.listElements().findFirst().orElseThrow());
      this.pool = new ThreadPoolExecutor(THREADS, THREADS, 30L, TimeUnit.SECONDS, new PriorityBlockingQueue<>(), r -> {
         Thread t = new Thread(r, "VoxyMap 2D map");
         t.setDaemon(true);
         t.setPriority(Thread.NORM_PRIORITY - 2);
         return t;
      });
      this.pool.allowCoreThreadTimeOut(true);
      this.background = new ThreadPoolExecutor(1, 1, 30L, TimeUnit.SECONDS, new PriorityBlockingQueue<>(), r -> {
         Thread t = new Thread(r, "VoxyMap 2D map background");
         t.setDaemon(true);
         t.setPriority(Thread.MIN_PRIORITY);
         return t;
      });
      this.background.allowCoreThreadTimeOut(true);
      VoxyMapClient.LOGGER.info("[VoxyMap] 2D map: cache {}, Bobby source {}", this.store.dir(), this.source.present() ? (this.source.save() ? "save " : "") + this.source.dirs().get(0) : "none");
   }

   /**
    * Подпись кэша: формат + свои ресурспаки (они меняют цвета блоков). Серверный ресурспак не учитывается: он
    * подключается не сразу при входе, и подпись то совпадала, то нет — весь кэш пересчитывался заново почти каждый запуск.
    * Ресурсы самих модов (Fabric кладёт их в список строкой с id мода) тоже не учитываются: иначе установка или
    * удаление любого мода пересчитывала бы всю карту. Встроенные паки модов (id с двоеточием) и файлы — учитываются.
    */
   private static int terrainSettingsHash() {
      int h = 1;
      h = h * 31 + VoxyMapSettings.terrainSlopes().ordinal();
      h = h * 31 + (VoxyMapSettings.terrainDepth() ? 1 : 0);
      h = h * 31 + VoxyMapSettings.biomeBlending().ordinal();
      h = h * 31 + VoxyMapSettings.minimapColors().ordinal();
      h = h * 31 + (VoxyMapSettings.waterTransparency() ? 1 : 0);
      h = h * 31 + (VoxyMapSettings.stainedGlassDisplayed() ? 1 : 0);
      h = h * 31 + (VoxyMapSettings.flowersDisplayed() ? 1 : 0);
      h = h * 31 + (VoxyMapSettings.adjustHeightForShortBlocks() ? 1 : 0);
      h = h * 31 + VoxyMapSettings.caveModeDepth();
      h = h * 31 + (VoxyMapSettings.mapLighting() ? 1 : 0);
      return h;
   }

   private static final int DEFAULT_TERRAIN_HASH = ((((1 * 31 + 0) * 31 + 1) * 31 + 1) * 31 + 0);

   private static int signature(Minecraft mc) {
      int h = FORMAT;
      try {
         java.util.List<String> ids = new ArrayList<>();
         for (String id : mc.getResourcePackRepository().getSelectedIds()) {
            if (!id.startsWith("server/") && !net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded(id)) {
               ids.add(id);
            }
         }

         java.util.Collections.sort(ids);
         for (String id : ids) {
            h = h * 31 + id.hashCode();
         }

         boolean isDefaultTerrain = VoxyMapSettings.terrainSlopes() == VoxyMapSettings.TerrainSlopes.DEFAULT_3D
            && VoxyMapSettings.terrainDepth()
            && VoxyMapSettings.biomeBlending() == VoxyMapSettings.BiomeBlending.NORMAL
            && VoxyMapSettings.minimapColors() == VoxyMapSettings.MinimapColors.TEXTURES
            && VoxyMapSettings.waterTransparency()
            && VoxyMapSettings.stainedGlassDisplayed()
            && VoxyMapSettings.flowersDisplayed()
            && VoxyMapSettings.adjustHeightForShortBlocks()
            && VoxyMapSettings.caveModeDepth() == 30
            && VoxyMapSettings.mapLighting();
         if (!isDefaultTerrain) {
            h = h * 31 + terrainSettingsHash();
         }
      } catch (RuntimeException ignored) {
      }

      return h;
   }

   public static void onTerrainSettingsChanged() {
      Minecraft mc = Minecraft.getInstance();
      if (mc != null && !mc.isSameThread()) {
         mc.execute(Map2dEngine::onTerrainSettingsChanged);
         return;
      }

      if (current != null) {
         current.close();
         current = null;
      }

      closeViewed();
   }

   public static void init() {
      ClientTickEvents.END_CLIENT_TICK.register(mc -> {
         Map2dEngine engine = get();
         if (engine != null) {
            engine.tick();
         }

         Map2dEngine other = viewed;
         if (other != null && engine != null) {
            other.tick();
         }
      });
   }

   /**
    * Движок для карты мира key: текущее измерение — обычный движок, другое (Незер из обычного мира, второй мир сервера) —
    * отдельный, только по кэшу Bobby. Одновременно держится один чужой движок.
    */
   public static Map2dEngine view(WorldKey key) {
      Map2dEngine base = get();
      if (base == null || key == null || key.equals(base.key)) {
         closeViewed();
         return base;
      }

      if (viewed != null && (viewed.level != base.level || !viewed.key.equals(key))) {
         closeViewed();
      }

      if (viewed == null) {
         viewed = new Map2dEngine(base.mc, base.level, key, MapDim.forDimension(base.level, key.dimension()), false);
         viewed.setWantedVariant(SURFACE);
      }

      return viewed;
   }

   /** Закрыть карту другого измерения (вернулись к своему, закрыли карту, сменился мир). */
   public static void closeViewed() {
      if (viewed != null) {
         viewed.close();
         viewed = null;
      }
   }

   /** Ключ мира, чей кэш показывает движок. */
   public WorldKey key() {
      return this.key;
   }

   public MapDim dim() {
      return this.dim;
   }

   /** Движок текущего мира (создаётся при первом обращении, пересоздаётся при смене мира или измерения). */
   public static Map2dEngine get() {
      Minecraft mc = Minecraft.getInstance();
      ClientLevel level = mc.level;
      if (current != null && current.level != level) {
         current.close();
         current = null;
         closeViewed();
      }

      if (level == null) {
         return null;
      }

      if (current == null) {
         current = new Map2dEngine(mc, level, WorldKey.of(mc, level), MapDim.of(level), true);
      }

      return current;
   }

   /** Открыта ли большая карта: фоновые работы идут быстрее, свежие чанки дорисовываются сразу. */
   public static void setMapOpen(boolean open) {
      mapOpen = open;
      Map2dEngine engine = current;
      if (engine != null && !engine.closed) {
         // пока карта открыта, фоновый досчёт кэша идёт в три потока, во время игры — в один
         int threads = open ? 3 : 1;
         if (open) {
            engine.background.setMaximumPoolSize(threads);
            engine.background.setCorePoolSize(threads);
         } else {
            engine.background.setCorePoolSize(threads);
            engine.background.setMaximumPoolSize(threads);
         }
      }
   }

   public Map2dTiles tiles() {
      return this.tiles;
   }

   /** Пометка из клиента: в чанке изменился блок, свет или пришёл сам чанк. */
   public static void chunkDirty(int cx, int cz) {
      Map2dEngine engine = current;
      if (engine != null && !engine.closed) {
         long key = chunkKey(cx, cz);
         if (!engine.dirtyChunks.containsKey(key)) {
            if (engine.dirtyChunks.size() > 20000) {
               return;
            }

            engine.dirtyChunks.put(key, System.nanoTime());
         }
      }
   }

   public static void blockChanged(int x, int z) {
      chunkDirty(x >> 4, z >> 4);
      if ((x & 15) == 15) {
         chunkDirty((x >> 4) + 1, z >> 4);
      }

      if ((z & 15) == 15) {
         chunkDirty(x >> 4, (z >> 4) + 1);
      }
   }

   private static long chunkKey(int x, int z) {
      return (long)x << 32 | z & 0xFFFFFFFFL;
   }

   private static long regionKey(int rx, int rz) {
      return (long)rx << 32 | rz & 0xFFFFFFFFL;
   }

   // ------------------------------------------------------------------------------------ основной поток

   private void tick() {
      if (this.closed) {
         return;
      }

      this.pump();
      this.tiles.drain();
      long now = System.nanoTime();
      if (this.live && !this.prewarmed && now - this.createdAt > 2_000_000_000L && this.mc.player != null) {
         // заранее в память — регионы вокруг игрока: первое открытие карты не ждёт диска
         this.prewarmed = true;
         int prx = this.mc.player.getBlockX() >> 9;
         int prz = this.mc.player.getBlockZ() >> 9;
         this.submit(new Job(PRIO_STALE, true) {
            @Override
            public void run() {
               for (int dz = -2; dz <= 2; dz++) {
                  for (int dx = -2; dx <= 2; dx++) {
                     Map2dEngine.this.region(prx + dx, prz + dz, SURFACE);
                  }
               }
            }
         });
      }

      if (this.live) {
         this.processDirtyChunks(now);
      }

      if (now - this.lastFlush > FLUSH_NANOS) {
         this.lastFlush = now;
         this.flushDirty();
      }

      if (!this.rescanning && this.source.present() && (this.lastRescan == 0L || now - this.lastRescan > RESCAN_NANOS)) {
         this.lastRescan = now;
         this.rescanning = true;
         this.submit(new Job(PRIO_PREBUILD - 1.0, true) {
            @Override
            public void run() {
               Map2dEngine.this.rescanAndPrebuild();
            }
         });
      }

      if (this.wantedVariant == SURFACE && now - this.lastLayerUse > 30_000_000_000L) {
         synchronized (this.parsedCache) {
            if (!this.parsedCache.isEmpty()) {
               this.parsedCache.clear();
               this.parsedBytes = 0L;
            }
         }
      }
   }

   /** Забирает просьбы рабочих потоков «посчитать регион» (живые чанки ищутся только здесь, в основном потоке). */
   void pump() {
      long[] need;
      int guard = 64;
      while (guard-- > 0 && (need = this.regionNeeds.poll()) != null) {
         this.requestRegion((int)need[0], (int)need[1], (int)need[2], Double.longBitsToDouble(need[3]), need[4] != 0L, (int)need[5]);
      }
   }

   void setWantedVariant(int variant) {
      if (variant != this.wantedVariant) {
         // в срезе слоёв фоновый досчёт поверхности не отбирает процессор: один поток
         int threads = mapOpen && variant == SURFACE ? 3 : 1;
         if (threads > this.background.getMaximumPoolSize()) {
            this.background.setMaximumPoolSize(threads);
            this.background.setCorePoolSize(threads);
         } else {
            this.background.setCorePoolSize(threads);
            this.background.setMaximumPoolSize(threads);
         }
      }

      this.wantedVariant = variant;
      if (variant != SURFACE) {
         this.lastLayerUse = System.nanoTime();
      }
   }

   Ready poll() {
      return this.ready.poll();
   }

   /** Отдать плитку отрисовщику, если она ему нужна (иначе пиксели не копируются и не копятся). */
   private void emit(RegionData data, int lvl, int tx, int tz, int variant) {
      if (data.level(lvl) != null && this.tiles.wants(lvl, tx, tz, variant)) {
         this.dbgEmit.incrementAndGet();
         this.ready.add(new Ready(lvl, tx, tz, variant, this.slice(data, lvl, tx, tz), false));
      }
   }

   /** Просьба отрисовщика: плитка нужна (из памяти, с диска или посчитать). Только основной поток. */
   void request(int lvl, int tx, int tz, int variant, double priority) {
      LevelKey key = new LevelKey(lvl, tx, tz, variant);
      if (this.tileInflight.putIfAbsent(key, Boolean.TRUE) != null) {
         return;
      }

      this.submit(new Job(priority, false) {
         @Override
         public void run() {
            try {
               Map2dEngine.this.loadTile(key, priority);
            } finally {
               Map2dEngine.this.tileInflight.remove(key);
            }
         }
      });
   }

   private void requestRegion(int rx, int rz, int variant, double priority, boolean background, int step) {
      if (this.closed) {
         return;
      }

      JobKey key = new JobKey(rx, rz, variant, step);
      // уже стоит в очереди с тем же или лучшим приоритетом — ничего; иначе ставим ещё раз, повыше (кто первый — посчитает)
      double rank = background ? Double.MAX_VALUE : priority;
      Double queued = this.regionInflight.get(key);
      if (queued != null && queued <= rank * 0.999) {
         return;
      }

      this.regionInflight.put(key, rank);
      long submittedAt = System.nanoTime();

      LevelChunk[] live = this.liveChunks(rx, rz);
      if (!background) {
         this.dbgFgRegions.incrementAndGet();
      }
      this.submit(new Job(priority, background) {
         @Override
         public void run() {
            try {
               if (variant != SURFACE && variant != Map2dEngine.this.wantedVariant) {
                  return;
               }

               Long done = Map2dEngine.this.computedAt.get(key);
               if (done != null && done - submittedAt > 0L) {
                  return;
               }

               Map2dEngine.this.computeRegion(rx, rz, variant, live, step);
               Map2dEngine.this.computedAt.put(key, System.nanoTime());
            } catch (RuntimeException | LinkageError e) {
               VoxyMapClient.LOGGER.warn("[VoxyMap] 2D region {} {} failed", rx, rz, e);
            } finally {
               Map2dEngine.this.regionInflight.remove(key, rank);
            }
         }
      });
   }

   /**
    * Настоящий загруженный чанк клиента или null: пустышки и подставные чанки Bobby пропускаются — их данные карта и так
    * берёт из кэша Bobby. Обычный API игры, без Voxy.
    */
   private LevelChunk realChunk(int cx, int cz) {
      LevelChunk chunk = this.level.getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, false);
      if (chunk == null || chunk instanceof net.minecraft.world.level.chunk.EmptyLevelChunk || chunk.getClass().getSimpleName().contains("FakeChunk")) {
         return null;
      }

      return chunk;
   }

   /** Настоящие (не из кэша Bobby) загруженные чанки региона и рамки с севера и запада: 33×33, null — нет. */
   private LevelChunk[] liveChunks(int rx, int rz) {
      if (!this.live || this.mc.player == null) {
         return null;
      }

      int pcx = this.mc.player.chunkPosition().x();
      int pcz = this.mc.player.chunkPosition().z();
      int radius = this.mc.options.getEffectiveRenderDistance() + 2;
      int cx0 = rx * 32 - 1;
      int cz0 = rz * 32 - 1;
      int fromX = Math.max(cx0, pcx - radius);
      int toX = Math.min(cx0 + 32, pcx + radius);
      int fromZ = Math.max(cz0, pcz - radius);
      int toZ = Math.min(cz0 + 32, pcz + radius);
      if (fromX > toX || fromZ > toZ) {
         return null;
      }

      LevelChunk[] result = null;
      for (int cz = fromZ; cz <= toZ; cz++) {
         for (int cx = fromX; cx <= toX; cx++) {
            LevelChunk chunk = this.realChunk(cx, cz);
            if (chunk != null) {
               if (result == null) {
                  result = new LevelChunk[33 * 33];
               }

               result[(cz - cz0) * 33 + cx - cx0] = chunk;
            }
         }
      }

      return result;
   }

   private void submit(Job job) {
      if (this.closed) {
         return;
      }

      (job.background ? this.background : this.pool).execute(new Job(job.priority, job.background) {
         @Override
         public void run() {
            if (!Map2dEngine.this.closed) {
               try {
                  job.run();
               } catch (RuntimeException | LinkageError e) {
                  VoxyMapClient.LOGGER.warn("[VoxyMap] 2D map job failed", e);
               }
            }
         }
      });
   }

   /** Дорисовка изменившихся чанков: через секунду после пометки (пока доедет свет и соседи). */
   private void processDirtyChunks(long now) {
      if (this.dirtyChunks.isEmpty()) {
         return;
      }

      int budget = mapOpen ? 48 : 3;
      List<long[]> jobs = new ArrayList<>();
      var it = this.dirtyChunks.long2LongEntrySet().fastIterator();
      while (it.hasNext() && budget > 0) {
         var e = it.next();
         if (now - e.getLongValue() < SETTLE_NANOS) {
            continue;
         }

         long key = e.getLongKey();
         it.remove();
         int cx = (int)(key >> 32);
         int cz = (int)key;
         LevelChunk chunk = this.realChunk(cx, cz);
         if (chunk == null) {
            continue;
         }

         ChunkAccess[] around = new ChunkAccess[9];
         for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
               around[(dz + 1) * 3 + dx + 1] = dx == 0 && dz == 0 ? chunk : this.level.getChunk(cx + dx, cz + dz, ChunkStatus.FULL, false);
            }
         }

         budget--;
         this.submit(new Job(PRIO_PATCH, !mapOpen) {
            @Override
            public void run() {
               Map2dEngine.this.patchChunk(cx, cz, around);
            }
         });
      }
   }

   /** При открытии карты: все настоящие загруженные чанки дорисовываются заново (в них могли меняться блоки). */
   public void refreshLoadedChunks() {
      if (!this.live || this.mc.player == null) {
         return;
      }

      int pcx = this.mc.player.chunkPosition().x();
      int pcz = this.mc.player.chunkPosition().z();
      int radius = this.mc.options.getEffectiveRenderDistance();
      long settled = System.nanoTime() - SETTLE_NANOS;
      for (int dz = -radius; dz <= radius; dz++) {
         for (int dx = -radius; dx <= radius; dx++) {
            if (this.realChunk(pcx + dx, pcz + dz) != null) {
               this.dirtyChunks.putIfAbsent(chunkKey(pcx + dx, pcz + dz), settled);
            }
         }
      }
   }

   // ------------------------------------------------------------------------------------ рабочие потоки

   private Object lock(int rx, int rz) {
      return this.regionLocks.computeIfAbsent(regionKey(rx, rz), k -> new Object());
   }

   private void loadTile(LevelKey key, double priority) {
      if (key.variant() != SURFACE && key.variant() != this.wantedVariant) {
         return;
      }

      if (key.lvl() <= 2) {
         int shift = 2 - key.lvl();
         int rx = key.x() >> shift;
         int rz = key.z() >> shift;
         this.dbgRequests.incrementAndGet();
         RegionData data = this.region(rx, rz, key.variant());
         if (data == null || data.level(key.lvl()) == null) {
            this.dbgNull.incrementAndGet();
            this.ready.add(new Ready(key.lvl(), key.x(), key.z(), key.variant(), null, false));
            if (this.hasSource(rx, rz)) {
               // срез слоёв считается с той детальностью, что нужна на экране: уровень 1 — каждая вторая колонка, 2 — четвёртая
               int step = key.variant() == SURFACE ? 1 : 1 << key.lvl();
               this.needRegion(rx, rz, key.variant(), priority, false, step);
               if (key.variant() != SURFACE && step < 4 && (data == null || data.l2 == null)) {
                  // сначала быстрый грубый вариант (каждая четвёртая колонка, в 16 раз дешевле), потом подробный
                  this.needRegion(rx, rz, key.variant(), priority - 500.0, false, 4);
               }
            }

            return;
         }

         this.dbgPixels.incrementAndGet();
         this.ready.add(new Ready(key.lvl(), key.x(), key.z(), key.variant(), this.slice(data, key.lvl(), key.x(), key.z()), false));
         if (key.variant() == SURFACE && this.isStale(rx, rz)) {
            this.needRegion(rx, rz, SURFACE, PRIO_STALE + priority, false, 1);
         }
      } else {
         int[] px = this.overview(key.lvl(), key.x(), key.z(), key.variant(), priority);
         this.ready.add(new Ready(key.lvl(), key.x(), key.z(), key.variant(), px, false));
      }
   }

   private void needRegion(int rx, int rz, int variant, double priority, boolean background, int step) {
      Double queued = this.regionInflight.get(new JobKey(rx, rz, variant, step));
      if (queued == null || queued > (background ? Double.MAX_VALUE : priority) * 1.001) {
         this.regionNeeds.add(new long[]{rx, rz, variant, Double.doubleToLongBits(priority), background ? 1L : 0L, step});
      }
   }

   private boolean hasSource(int rx, int rz) {
      return this.source.region(BobbySource.key(rx, rz)) != null;
   }

   private long sourceStamp(int rx, int rz) {
      BobbySource.RegionFile file = this.source.region(BobbySource.key(rx, rz));
      return file == null ? 0L : file.modified();
   }

   private long cacheStamp(int rx, int rz) {
      return this.knownStamps.computeIfAbsent(regionKey(rx, rz), k -> this.store.regionStamp(rx, rz, true));
   }

   private boolean isStale(int rx, int rz) {
      long have = this.cacheStamp(rx, rz);
      return have < 0L || this.sourceStamp(rx, rz) > have;
   }

   /** Плитка 128² уровня lvl ≤ 2 из данных региона. */
   private int[] slice(RegionData data, int lvl, int tx, int tz) {
      int[] src = data.level(lvl);
      if (src == null) {
         return null;
      }

      int side = REGION >> lvl;
      int per = side / W;
      int ox = Math.floorMod(tx, per) * W;
      int oz = Math.floorMod(tz, per) * W;
      int[] out = new int[W * W];
      synchronized (data) {
         for (int z = 0; z < W; z++) {
            System.arraycopy(src, (oz + z) * side + ox, out, z * W, W);
         }
      }

      return out;
   }

   /** Регион из памяти или с диска (только поверхность); null — не посчитан. */
   private RegionData region(int rx, int rz, int variant) {
      RegionKey key = new RegionKey(rx, rz, variant);
      synchronized (this.regionCache) {
         RegionData data = this.regionCache.get(key);
         if (data != null && variant == SURFACE && (data.l0 == null || data.l1 == null)) {
            // неполная поверхность (грубая копия из bobby.24–27) — считается отсутствующей и пересчитывается целиком
            this.regionCache.remove(key);
            data = null;
         }

         if (data != null) {
            return data;
         }
      }

      Map2dStore disk = this.storeFor(variant);
      if (variant != SURFACE) {
         // срез с диска годится, только если файл Bobby с тех пор не менялся
         long stamp = disk.regionStamp(rx, rz);
         if (stamp < 0L || this.sourceStamp(rx, rz) > stamp) {
            return null;
         }
      }

      int[] l2 = disk.readRegionLevel(rx, rz, 2);
      if (l2 == null) {
         return null;
      }

      int[] l1 = disk.readRegionLevel(rx, rz, 1);
      int[] l0 = disk.readRegionLevel(rx, rz, 0);
      short[] tops = disk.readTops(rx, rz);
      if (variant == SURFACE && (l1 == null || l0 == null || tops == null)) {
         return null;
      }

      RegionData data = new RegionData(l0, l1, l2, tops);
      this.remember(key, data);
      return data;
   }

   private void remember(RegionKey key, RegionData data) {
      synchronized (this.regionCache) {
         RegionData kept = this.regionCache.get(key);
         if (kept != null && key.variant() != SURFACE && kept.finest() < data.finest()) {
            // грубый расчёт среза закончился позже подробного — подробный остаётся
            return;
         }

         RegionData old = this.regionCache.put(key, data);
         if (old != null) {
            this.cacheBytes -= bytes(old);
         }

         this.cacheBytes += bytes(data);
         var it = this.regionCache.entrySet().iterator();
         while (this.cacheBytes > MEMORY_BUDGET && it.hasNext()) {
            var e = it.next();
            if (e.getKey().equals(key) || this.dirtyRegions.containsKey(regionKey(e.getKey().rx(), e.getKey().rz())) && e.getKey().variant() == SURFACE) {
               continue;
            }

            this.cacheBytes -= bytes(e.getValue());
            it.remove();
         }
      }
   }

   private static long bytes(RegionData d) {
      return ((d.l0 == null ? 0 : d.l0.length) + (d.l1 == null ? 0 : d.l1.length) + d.l2.length) * 4L + (d.tops == null ? 0 : d.tops.length * 2L);
   }

   /** Высота верха колонки по уже посчитанной поверхности; NaN — неизвестно. */
   public double topAt(double x, double z) {
      int bx = (int)Math.floor(x);
      int bz = (int)Math.floor(z);
      RegionData data;
      synchronized (this.regionCache) {
         data = this.regionCache.get(new RegionKey(bx >> 9, bz >> 9, SURFACE));
      }

      // Регион, посчитанный на крупном масштабе (step > 1), высот не хранит — tops нет (вылет 15.10.2026 при наведении)
      if (data == null || data.tops == null) {
         return Double.NaN;
      }

      short top = data.tops[(bz & 511) * REGION + (bx & 511)];
      return top == Short.MIN_VALUE ? Double.NaN : top;
   }

   /** Окружение расчёта для варианта: поверхность (в Незере — под крышей) или срез слоёв на высоте variant. */
   /** Папка кэша варианта: поверхность — основная, срезы — v/L&lt;y&gt;, пещеры — v/C&lt;y&gt;, крышка — v/K&lt;y&gt;. */
   private Map2dStore storeFor(int variant) {
      if (variant == SURFACE) {
         return this.store;
      }

      return this.variantStores.computeIfAbsent(variant, v -> {
         String name = isCap(v) ? "K" + (v - CAP_BASE) : v > CAVE_BASE / 2 ? "C" + (v - CAVE_BASE) : "L" + v;
         return new Map2dStore(this.store.dir().resolve("v").resolve(name), this.storeSignature);
      });
   }

   /**
    * Картинка области [x0, x1) × [z0, z1) блоков из того, что видно на 2D-карте (вариант variant), в PNG в папку dir.
    * 1 пиксель = 1 блок; если сторона больше 4096 — берётся уменьшенный уровень (до 4 блоков на пиксель) и шаг выборки.
    * Считается в фоне; результат — путь к файлу (или исключение).
    */
   public java.util.concurrent.CompletableFuture<Path> exportArea(int x0, int z0, int x1, int z1, int variant, Path dir) {
      java.util.concurrent.CompletableFuture<Path> result = new java.util.concurrent.CompletableFuture<>();
      this.submit(new Job(0.0, false) {
         @Override
         public void run() {
            try {
               result.complete(Map2dEngine.this.writeArea(x0, z0, x1, z1, variant, dir));
            } catch (Exception e) {
               result.completeExceptionally(e);
            }
         }
      });
      return result;
   }

   private Path writeArea(int x0, int z0, int x1, int z1, int variant, Path dir) throws IOException {
      int lvl = 0;
      while (lvl < 2 && Math.max(x1 - x0, z1 - z0) >> lvl > 4096) {
         lvl++;
      }

      int level0 = lvl;
      int unit = 1 << lvl;
      int stride = Math.max(1, (int)Math.ceil(Math.max(x1 - x0, z1 - z0) / (double)unit / 4096.0));
      int w = Math.max(1, (x1 - x0) / unit / stride);
      int h = Math.max(1, (z1 - z0) / unit / stride);
      int side = REGION >> lvl;
      com.mojang.blaze3d.platform.NativeImage image = new com.mojang.blaze3d.platform.NativeImage(w, h, true);
      try {
         Map<Long, int[]> regions = new HashMap<>();
         for (int py = 0; py < h; py++) {
            int bz = z0 + py * stride * unit;
            for (int px = 0; px < w; px++) {
               int bx = x0 + px * stride * unit;
               int rx = bx >> 9;
               int rz = bz >> 9;
               int[] pixels = regions.computeIfAbsent(regionKey(rx, rz), k -> {
                  RegionData data = this.region(rx, rz, variant);
                  int[] level = data == null ? null : data.level(level0);
                  if (level == null && data != null) {
                     level = data.l2;
                  }

                  return level == null ? new int[0] : level;
               });
               int argb = 0;
               if (pixels.length > 0) {
                  int s = (int)Math.round(Math.sqrt(pixels.length));
                  int k = REGION / s;
                  argb = pixels[((bz & 511) / k) * s + (bx & 511) / k];
               }

               image.setPixelABGR(px, py, MinimapRenderer.argbToAbgr(argb));
            }
         }

         Files.createDirectories(dir);
         String stamp = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd_HH.mm.ss"));
         Path file = dir.resolve("voxymap-area-" + stamp + ".png");
         image.writeToFile(file);
         return file;
      } finally {
         image.close();
      }
   }

   /** Блоки крышки среза одной плитки уровня 0 (128×128): состояние и окраска (-1 — без окраски). */
   record CapCells(net.minecraft.world.level.block.state.BlockState[] states, int[] tints) {
   }

   /** Блоки крышки среза для плитки (tx, tz) уровня 0; null — ещё не посчитаны (расчёт заказан). */
   CapCells capCells(int tx, int tz, int slice, double priority) {
      int variant = capVariant(slice);
      int rx = tx >> 2;
      int rz = tz >> 2;
      RegionData data;
      synchronized (this.regionCache) {
         data = this.regionCache.get(new RegionKey(rx, rz, variant));
      }

      if (data == null || data.capStates == null) {
         if (this.hasSource(rx, rz)) {
            this.needRegion(rx, rz, variant, priority, false, 1);
         }

         return null;
      }

      net.minecraft.world.level.block.state.BlockState[] states = new net.minecraft.world.level.block.state.BlockState[W * W];
      int[] tints = new int[W * W];
      int ox = Math.floorMod(tx, 4) * W;
      int oz = Math.floorMod(tz, 4) * W;
      for (int z = 0; z < W; z++) {
         System.arraycopy(data.capStates, (oz + z) * REGION + ox, states, z * W, W);
         System.arraycopy(data.capTints, (oz + z) * REGION + ox, tints, z * W, W);
      }

      return new CapCells(states, tints);
   }

   public static int caveVariant(int y) {
      return CAVE_BASE + y;
   }

   public static int capVariant(int y) {
      return CAP_BASE + y;
   }

   private static boolean isCap(int variant) {
      return variant != SURFACE && variant > CAP_BASE / 2;
   }

   private ShadeEnv env(int variant) {
      if (isCap(variant)) {
         return this.env(variant - CAP_BASE);
      }

      boolean lighting = VoxyMapSettings.mapLighting();
      int depth = VoxyMapSettings.caveModeDepth();
      if (variant != SURFACE && variant > CAVE_BASE / 2) {
         return this.baseEnv.sliced(variant - CAVE_BASE, depth, false, lighting);
      }

      if (variant != SURFACE) {
         return this.baseEnv.sliced(variant, variant - this.dim.minY() + 1, true, lighting);
      }

      if (this.ceiling) {
         int top = this.dim.minY() + this.dim.logicalHeight() - 1;
         return this.baseEnv.sliced(top, top - this.dim.minY() + 1, false, lighting);
      }

      return lighting ? this.baseEnv : this.baseEnv.sliced(TerrainTone.NO_CAVE, depth, false, false);
   }

   /** Чанки региона и рамки (33×33): из файла Bobby, поверх — живые. */
   private Map2dChunks.Chunk[] gather(int rx, int rz, int variant, LevelChunk[] live) {
      long rkey = regionKey(rx, rz);
      Map2dChunks.Chunk[] parsed = null;
      if (variant != SURFACE) {
         synchronized (this.parsedCache) {
            parsed = this.parsedCache.get(rkey);
         }
      }

      if (parsed == null) {
         parsed = new Map2dChunks.Chunk[33 * 33];
         this.readInto(parsed, rx, rz, 0, 0, 31, 31, 1, 1);
         this.readInto(parsed, rx - 1, rz, 31, 0, 31, 31, 0, 1);
         this.readInto(parsed, rx, rz - 1, 0, 31, 31, 31, 1, 0);
         this.readInto(parsed, rx - 1, rz - 1, 31, 31, 31, 31, 0, 0);
         if (variant != SURFACE) {
            long size = 0L;
            for (Map2dChunks.Chunk c : parsed) {
               size += c == null ? 0 : c.bytes();
            }

            synchronized (this.parsedCache) {
               this.parsedCache.put(rkey, parsed);
               this.parsedBytes += size;
               var it = this.parsedCache.entrySet().iterator();
               while (this.parsedBytes > PARSED_BUDGET && this.parsedCache.size() > 1 && it.hasNext()) {
                  var e = it.next();
                  if (e.getKey() == rkey) {
                     continue;
                  }

                  for (Map2dChunks.Chunk c : e.getValue()) {
                     this.parsedBytes -= c == null ? 0 : c.bytes();
                  }

                  it.remove();
               }
            }
         }
      }

      Map2dChunks.Chunk[] chunks = parsed.clone();
      if (live != null) {
         for (int i = 0; i < live.length; i++) {
            if (live[i] != null) {
               chunks[i] = new Map2dChunks.LiveChunk(live[i]);
            }
         }
      }

      return chunks;
   }

   /** Чанки (fromX..toX, fromZ..toZ) региона (rx, rz) в сетку 33×33, начиная с клетки (gx, gz). */
   private void readInto(Map2dChunks.Chunk[] grid, int rx, int rz, int fromX, int fromZ, int toX, int toZ, int gx, int gz) {
      BobbySource.RegionFile file = this.source.region(BobbySource.key(rx, rz));
      if (file == null) {
         return;
      }

      try (Map2dRegionFile mca = Map2dRegionFile.open(file.path())) {
         for (int z = fromZ; z <= toZ; z++) {
            for (int x = fromX; x <= toX; x++) {
               int i = z * 32 + x;
               if (!mca.has(i)) {
                  continue;
               }

               CompoundTag nbt = mca.read(i);
               if (nbt != null && this.source.save() && !nbt.getStringOr("Status", "minecraft:full").equals("minecraft:full")) {
                  // в сохранении у края созданного лежат недостроенные чанки (без поверхности и деревьев) — их не рисуем
                  continue;
               }

               Map2dChunks.NbtChunk chunk = Map2dChunks.fromNbt(nbt, rx * 32 + x, rz * 32 + z, this.level, this.dim.minY(), this.biomeCache, this.fallbackBiome);
               if (chunk != null) {
                  grid[(gz + z - fromZ) * 33 + gx + x - fromX] = chunk;
               }
            }
         }
      } catch (IOException e) {
         VoxyMapClient.LOGGER.debug("[VoxyMap] cannot read {}", file.path(), e);
      }
   }

   private void computeRegion(int rx, int rz, int variant, LevelChunk[] live, int step) {
      if (variant == SURFACE) {
         // поверхность всегда считается полностью (грубый расчёт — только для срезов слоёв)
         step = 1;
      }

      if (variant == SURFACE && live == null && !this.isStale(rx, rz) && this.region(rx, rz, SURFACE) != null) {
         return;
      }

      int coarse = Integer.numberOfTrailingZeros(step);
      if (variant != SURFACE) {
         RegionData have;
         synchronized (this.regionCache) {
            have = this.regionCache.get(new RegionKey(rx, rz, variant));
         }

         if (have != null && have.finest() <= coarse && !(isCap(variant) && step == 1 && have.capStates == null)) {
            return;
         }
      }

      long started = System.nanoTime();
      long stamp = this.sourceStamp(rx, rz);
      Map2dChunks.Chunk[] chunks = this.gather(rx, rz, variant, live);
      boolean any = false;
      for (int z = 1; z < 33 && !any; z++) {
         for (int x = 1; x < 33; x++) {
            if (chunks[z * 33 + x] != null) {
               any = true;
               break;
            }
         }
      }

      int w = REGION / step;
      int cell = 16 / step;
      net.minecraft.world.level.block.state.BlockState[] capStates = null;
      int[] capTints = null;
      int[] base = new int[w * w];
      short[] tops = step == 1 ? new short[w * w] : null;
      if (tops != null) {
         Arrays.fill(tops, Short.MIN_VALUE);
      }

      if (any) {
         Map2dArea area = new Map2dArea(this.level, this.dim, rx * REGION, rz * REGION, rx * 32 - 1, rz * 32 - 1, 33, chunks, step);
         TerrainTone writer = this.writers.get();
         int[] px = writer.computeGrid(this.env(variant), area, w, 0)[0];
         int[] heights = writer.lastHeights;
         boolean[] found = writer.lastFound;
         int[] firstY = writer.lastFirstY;
         int capY = isCap(variant) ? variant - CAP_BASE : Integer.MIN_VALUE;
         if (capY != Integer.MIN_VALUE && step == 1) {
            capStates = new net.minecraft.world.level.block.state.BlockState[w * w];
            capTints = new int[w * w];
         }

         net.minecraft.core.BlockPos.MutableBlockPos capPos = new net.minecraft.core.BlockPos.MutableBlockPos();
         for (int cz = 0; cz < 32; cz++) {
            for (int cx = 0; cx < 32; cx++) {
               if (chunks[(cz + 1) * 33 + cx + 1] == null) {
                  continue;
               }

               for (int z = 0; z < cell; z++) {
                  int row = (cz * cell + z) * w + cx * cell;
                  int hrow = (cz * cell + z + 1) * (w + 1) + cx * cell + 1;
                  for (int x = 0; x < cell; x++) {
                     int i = row + x;
                     if (capY != Integer.MIN_VALUE && firstY[i] != capY) {
                        // крышка: только блоки ровно на высоте среза, сквозь остальное видно 3D ниже
                        continue;
                     }

                     base[i] = px[i] | 0xFF000000;
                     if (capStates != null) {
                        // «честная» крышка: какой блок стоит на срезе и как его красит биом
                        int lx = cx * cell + x;
                        int lz = cz * cell + z;
                        net.minecraft.world.level.block.state.BlockState state = area.state(lx, capY, lz);
                        capStates[i] = state;
                        capPos.set(rx * REGION + lx, capY, rz * REGION + lz);
                        BlockTone.Info info = BlockTone.info(state, this.level, capPos);
                        capTints[i] = info.tintIndex() >= 0 ? BlockTone.tintColor(state, info, area, capPos) : -1;
                     }

                     if (tops != null) {
                        int h = heights[hrow + x];
                        if (found[i] && h != Integer.MIN_VALUE) {
                           tops[i] = (short)Math.max(Short.MIN_VALUE + 1, Math.min(Short.MAX_VALUE, h));
                        }
                     }
                  }
               }
            }
         }
      }

      int[] l0 = step == 1 ? base : null;
      int[] l1 = step == 1 ? mip(base, REGION) : step == 2 ? base : null;
      int[] l2 = step == 4 ? base : mip(l1, REGION / 2);
      RegionData data = new RegionData(l0, l1, l2, tops);
      data.capStates = capStates;
      data.capTints = capTints;
      synchronized (this.lock(rx, rz)) {
         this.remember(new RegionKey(rx, rz, variant), data);
         try {
            this.storeFor(variant).writeRegion(rx, rz, stamp, l0, l1, l2, tops);
            if (variant == SURFACE) {
               this.knownStamps.put(regionKey(rx, rz), stamp);
               this.dirtyRegions.remove(regionKey(rx, rz));
            }
         } catch (IOException e) {
            VoxyMapClient.LOGGER.warn("[VoxyMap] cannot write 2D cache for region {} {}", rx, rz, e);
         }
      }

      for (int lvl = 0; lvl <= 2; lvl++) {
         int per = 4 >> lvl;
         for (int tz = 0; tz < per; tz++) {
            for (int tx = 0; tx < per; tx++) {
               int gx = rx * per + tx;
               int gz = rz * per + tz;
               this.emit(data, lvl, gx, gz, variant);
            }
         }
      }

      this.invalidateAncestors(rx, rz, variant);
      long took = System.nanoTime() - started;
      synchronized (this) {
         this.computedRegions++;
         this.computeNanos += took;
      }
   }

   /** Уменьшение вдвое усреднением непрозрачных точек 2×2 (мипмап). */
   static int[] mip(int[] src, int side) {
      int half = side / 2;
      int[] out = new int[half * half];
      mipArea(src, side, out, 0, 0, half, half);
      return out;
   }

   /** Пересчёт части уменьшенной копии: точки (ox..ox+w, oz..oz+h) уровня out (сторона side/2). */
   private static void mipArea(int[] src, int side, int[] out, int ox, int oz, int w, int h) {
      int half = side / 2;
      for (int z = oz; z < oz + h; z++) {
         for (int x = ox; x < ox + w; x++) {
            int r = 0;
            int g = 0;
            int b = 0;
            int n = 0;
            for (int dz = 0; dz < 2; dz++) {
               int row = (z * 2 + dz) * side + x * 2;
               for (int dx = 0; dx < 2; dx++) {
                  int c = src[row + dx];
                  if (c >>> 24 != 0) {
                     r += c >> 16 & 0xFF;
                     g += c >> 8 & 0xFF;
                     b += c & 0xFF;
                     n++;
                  }
               }
            }

            out[z * half + x] = n == 0 ? 0 : 0xFF000000 | r / n << 16 | g / n << 8 | b / n;
         }
      }
   }

   /** Дорисовка одного живого чанка поверх посчитанного региона. */
   private void patchChunk(int cx, int cz, ChunkAccess[] around) {
      int rx = cx >> 5;
      int rz = cz >> 5;
      RegionData data = this.region(rx, rz, SURFACE);
      if (data == null || data.l0 == null || data.l1 == null) {
         this.needRegion(rx, rz, SURFACE, PRIO_PATCH, !mapOpen, 1);
         return;
      }

      TerrainTone writer = this.writers.get();
      int[] px = writer.computeChunk(this.env(SURFACE), around, cx, cz, 0);
      int[] heights = writer.lastHeights;
      boolean[] found = writer.lastFound;
      int lx = (cx & 31) * 16;
      int lz = (cz & 31) * 16;
      synchronized (this.lock(rx, rz)) {
         synchronized (data) {
            for (int z = 0; z < 16; z++) {
               for (int x = 0; x < 16; x++) {
                  int i = (lz + z) * REGION + lx + x;
                  data.l0[i] = px[z * 16 + x] | 0xFF000000;
                  int h = heights[(z + 1) * 17 + x + 1];
                  if (data.tops != null) {
                     data.tops[i] = found[z * 16 + x] && h != Integer.MIN_VALUE ? (short)Math.max(Short.MIN_VALUE + 1, Math.min(Short.MAX_VALUE, h)) : Short.MIN_VALUE;
                  }
               }
            }

            mipArea(data.l0, REGION, data.l1, lx / 2, lz / 2, 8, 8);
            mipArea(data.l1, REGION / 2, data.l2, lx / 4, lz / 4, 4, 4);
         }

         this.dirtyRegions.put(regionKey(rx, rz), Boolean.TRUE);
      }

      this.emit(data, 0, cx >> 3, cz >> 3, SURFACE);
      this.emit(data, 1, cx >> 4, cz >> 4, SURFACE);
      this.emit(data, 2, rx, rz, SURFACE);
   }

   /** Запись дорисованных регионов на диск и пометка обзорных плиток над ними. */
   private void flushDirty() {
      if (this.dirtyRegions.isEmpty()) {
         return;
      }

      List<Long> keys = new ArrayList<>(this.dirtyRegions.keySet());
      this.submit(new Job(PRIO_PATCH, true) {
         @Override
         public void run() {
            for (long key : keys) {
               Map2dEngine.this.writeDirty((int)(key >> 32), (int)key);
            }
         }
      });
   }

   private void writeDirty(int rx, int rz) {
      synchronized (this.lock(rx, rz)) {
         if (this.dirtyRegions.remove(regionKey(rx, rz)) == null) {
            return;
         }

         RegionData data;
         synchronized (this.regionCache) {
            data = this.regionCache.get(new RegionKey(rx, rz, SURFACE));
         }

         if (data == null) {
            return;
         }

         try {
            long stamp = this.knownStamps.getOrDefault(regionKey(rx, rz), this.sourceStamp(rx, rz));
            synchronized (data) {
               this.store.writeRegion(rx, rz, Math.max(0L, stamp), data.l0, data.l1, data.l2, data.tops);
            }
         } catch (IOException e) {
            VoxyMapClient.LOGGER.warn("[VoxyMap] cannot write 2D cache for region {} {}", rx, rz, e);
         }
      }

      this.invalidateAncestors(rx, rz, SURFACE);
   }

   /** Обзорные плитки (уровни 3…7) над регионом устарели: удаляются и пересоберутся, когда понадобятся. */
   private void invalidateAncestors(int rx, int rz, int variant) {
      for (int lvl = 3; lvl <= MAX_LEVEL; lvl++) {
         int tx = rx >> (lvl - 2);
         int tz = rz >> (lvl - 2);
         LevelKey key = new LevelKey(lvl, tx, tz, variant);
         this.overviewGen.merge(key, 1, Integer::sum);
         synchronized (this.overviewCache) {
            this.overviewCache.remove(key);
         }

         this.storeFor(variant).deleteOverview(lvl, tx, tz);

         if (this.tiles.wants(lvl, tx, tz, variant)) {
            this.ready.add(new Ready(lvl, tx, tz, variant, null, true));
         }
      }
   }

   /** Плитка обзора уровня ≥ 3: из памяти, с диска или собрать из четырёх плиток уровнем ниже. */
   private int[] overview(int lvl, int tx, int tz, int variant, double priority) {
      LevelKey key = new LevelKey(lvl, tx, tz, variant);
      synchronized (this.overviewCache) {
         int[] px = this.overviewCache.get(key);
         if (px != null) {
            return px;
         }
      }

      int[] cached = this.storeFor(variant).readOverview(lvl, tx, tz);
      if (cached != null) {
         this.rememberOverview(key, cached);
         return cached;
      }

      int gen = this.overviewGen.getOrDefault(key, 0);
      int[] out = new int[W * W];
      boolean any = false;
      for (int dz = 0; dz < 2; dz++) {
         for (int dx = 0; dx < 2; dx++) {
            int[] child;
            if (lvl == 3) {
               int rx = tx * 2 + dx;
               int rz = tz * 2 + dz;
               RegionData data = this.region(rx, rz, variant);
               child = data == null ? null : data.l2;
               if (data == null && this.hasSource(rx, rz)) {
                  this.needRegion(rx, rz, variant, priority + 1.0E6, false, variant == SURFACE ? 1 : 4);
               }
            } else {
               child = this.overview(lvl - 1, tx * 2 + dx, tz * 2 + dz, variant, priority);
            }

            if (child != null) {
               any = true;
               int[] half = new int[(W / 2) * (W / 2)];
               mipArea(child, W, half, 0, 0, W / 2, W / 2);
               for (int z = 0; z < W / 2; z++) {
                  System.arraycopy(half, z * (W / 2), out, (dz * W / 2 + z) * W + dx * W / 2, W / 2);
               }
            }
         }
      }

      if (this.overviewGen.getOrDefault(key, 0) == gen) {
         this.rememberOverview(key, out);
         if (any) {
            try {
               this.storeFor(variant).writeOverview(lvl, tx, tz, out);
            } catch (IOException e) {
               VoxyMapClient.LOGGER.debug("[VoxyMap] cannot write overview", e);
            }
         }
      }

      return out;
   }

   private void rememberOverview(LevelKey key, int[] px) {
      synchronized (this.overviewCache) {
         this.overviewCache.put(key, px);
         while (this.overviewCache.size() > 600) {
            var it = this.overviewCache.entrySet().iterator();
            it.next();
            it.remove();
         }
      }
   }

   /** Пересмотр кэша Bobby и фоновый досчёт регионов, у которых нет кэша или он старше файла Bobby. */
   private void rescanAndPrebuild() {
      try {
         this.source.rescan(0L);
         double px = this.mc.player == null ? 0.0 : this.mc.player.getX();
         double pz = this.mc.player == null ? 0.0 : this.mc.player.getZ();
         List<long[]> stale = new ArrayList<>();
         for (Map.Entry<Long, BobbySource.RegionFile> e : this.source.regions().entrySet()) {
            int rx = BobbySource.keyX(e.getKey());
            int rz = BobbySource.keyZ(e.getKey());
            if (this.isStale(rx, rz)) {
               double dx = rx * 512.0 + 256.0 - px;
               double dz = rz * 512.0 + 256.0 - pz;
               stale.add(new long[]{rx, rz, (long)(dx * dx + dz * dz)});
            }
         }

         stale.sort((a, b) -> Long.compare(a[2], b[2]));
         for (long[] s : stale) {
            this.needRegion((int)s[0], (int)s[1], SURFACE, PRIO_PREBUILD + Math.sqrt(s[2]), true, 1);
         }

         if (!stale.isEmpty()) {
            VoxyMapClient.LOGGER.info("[VoxyMap] 2D map: {} of {} Bobby regions need (re)building", stale.size(), this.source.regions().size());
         }
      } finally {
         this.rescanning = false;
      }
   }

   /** Сколько регионов посчитано и среднее время (для самотеста и отладки). */
   public synchronized String stats() {
      return String.format(java.util.Locale.ROOT, "req=%d null=%d px=%d fgReg=%d emit=%d regions=%d avg=%.0fms queue=%d",
         this.dbgRequests.get(), this.dbgNull.get(), this.dbgPixels.get(), this.dbgFgRegions.get(), this.dbgEmit.get(), this.computedRegions,
         this.computedRegions == 0 ? 0.0 : this.computeNanos / 1.0E6 / this.computedRegions, this.pool.getQueue().size() + this.background.getQueue().size());
   }

   public synchronized int computedRegions() {
      return this.computedRegions;
   }

   public int queued() {
      return this.pool.getQueue().size() + this.pool.getActiveCount() + this.background.getQueue().size();
   }

   private void close() {
      this.flushDirtyNow();
      this.closed = true;
      this.pool.shutdownNow();
      this.background.shutdownNow();
      this.tiles.close();
      synchronized (this.regionCache) {
         this.regionCache.clear();
      }

      synchronized (this.parsedCache) {
         this.parsedCache.clear();
      }
   }

   /** При выходе из мира дорисованное не должно пропасть: пишем сразу, в этом потоке. */
   private void flushDirtyNow() {
      for (long key : new ArrayList<>(this.dirtyRegions.keySet())) {
         this.writeDirty((int)(key >> 32), (int)key);
      }
   }
}
