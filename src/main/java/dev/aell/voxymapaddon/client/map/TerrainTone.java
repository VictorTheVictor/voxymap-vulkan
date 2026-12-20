package dev.aell.voxymapaddon.client.map;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.AirBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ComparatorBlock;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.FlowerBlock;
import net.minecraft.world.level.block.IceBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.PitcherCropBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.RepeaterBlock;
import net.minecraft.world.level.block.TallFlowerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;

/**
 * Цвет пикселей карты. Работа в три прохода по сетке: (1) каждая колонка разбирается в {@link Profile}
 * (опорная высота, верхний сплошной блок, стопка прозрачных слоёв); (2) по профилям и соседним высотам
 * считаются уклоны; (3) цвет собирается из профиля чистыми функциями: подложка слоёв, базовый цвет,
 * глубина, склон, таблица яркости по уровням.
 * Требования к результату описаны в docs/cleanroom/SPEC-terrain-color.md; числа в этом классе взяты оттуда.
 */
public final class TerrainTone {
   public static final int NO_CAVE = ShadeEnv.NO_CAVE;

   private static final int VOID_COLOR = 0xFF0A0017;
   private static final int CAVE_VOID_COLOR = 0xFF000000;
   private static final int MAX_LAYERS = 5;
   private static final int SKY_LEVELS = 5;
   private static final int GLOW_CHANNEL_SUM = 407;
   private static final int LEAP_MIN_DEPTH = 5;
   private static final int SLOPE_MIN = -128;
   private static final int SLOPE_MAX = 127;
   private static final int NO_HEIGHT = Integer.MIN_VALUE;
   private static final int FULL_SKY = 15;
   private static final float END_LIKE_AMBIENT = 0.25F;
   private static final float LIGHT_BASE = 9.0F;
   private static final float LIGHT_SPAN = 24.0F;

   /** Высоты последней сетки, включая рамку сверху и слева: (w+1)^2 значений. */
   public int[] lastHeights;
   private int bigCells = -1;
   private int[] bigHeights;
   private Profile[] bigProfiles;
   private boolean[] bigFound;
   private int[] bigFirstY;
   private int[] bigPlane;
   /** Для каждой колонки: найден ли сплошной блок. */
   public boolean[] lastFound;
   /** Высота самого верхнего принятого блока колонки или Integer.MIN_VALUE, если принятых не было. */
   public int[] lastFirstY;

   private final BiomeBlend blend = new BiomeBlend();
   private final BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();

   // ================= окружение и время суток =================

   /** Режим освещения измерения: число уровней, включён ли учёт света, яркость при одном уровне. */
   private record Lighting(int levels, boolean enabled, float single) {
      static final Lighting FLAT = new Lighting(1, false, 1.0F);
      static final Lighting SKYLIT = new Lighting(SKY_LEVELS, true, 1.0F);
   }

   /** Цвет теней измерения. */
   private record Shadow(float r, float g, float b) {
      static final Shadow OVERWORLD = new Shadow(0.518F, 0.678F, 1.0F);
      static final Shadow NETHER = new Shadow(1.0F, 0.0F, 0.0F);
      static final Shadow NEUTRAL = new Shadow(1.0F, 1.0F, 1.0F);
   }

   public static ShadeEnv environment(ClientLevel level, int caveStart) {
      return environment(level, MapDim.of(level), caveStart);
   }

   public static ShadeEnv environment(ClientLevel level, MapDim dim, int caveStart) {
      Lighting lighting = lightingOf(level, dim);
      Shadow shadow = dim.overworld() ? Shadow.OVERWORLD : dim.nether() ? Shadow.NETHER : Shadow.NEUTRAL;
      return new ShadeEnv(level, caveStart, lighting.levels(), lighting.enabled(), lighting.single(),
         shadow.r(), shadow.g(), shadow.b());
   }

   /** Яркий фон (как в Энде) важнее наличия неба; в остальных случаях небо даёт уровни, без неба один уровень по времени суток. */
   private static Lighting lightingOf(ClientLevel level, MapDim dim) {
      float ambient = dim.ambientLight();
      if (ambient >= END_LIKE_AMBIENT) {
         return Lighting.FLAT;
      }

      return dim.hasSky() ? Lighting.SKYLIT : new Lighting(1, true, sunBrightness(level, ambient));
   }

   public static float sunBrightness(ClientLevel level) {
      return sunBrightness(level, level.dimensionType().ambientLight());
   }

   /** Смесь постоянной подсветки измерения и доли дня: чем светлее день, тем ближе к единице. */
   public static float sunBrightness(ClientLevel level, float ambientLight) {
      float skyFactor = level.environmentAttributes().getValue(EnvironmentAttributes.SKY_LIGHT_FACTOR, BlockPos.ZERO);
      float dayShare = Math.clamp((skyFactor - 0.24F) / 0.76F, 0.0F, 1.0F);
      float constant = Math.min(1.0F, ambientLight * 24.0F / 15.0F);
      return constant + (1.0F - constant) * dayShare;
   }

   /** Номер уровня для показа сейчас: 0 днём, levels-1 глухой ночью. */
   public static int displayLevel(ClientLevel level, int levels) {
      int steps = levels - 1;
      if (steps <= 0) {
         return 0;
      }

      float darkness = 1.0F - Math.min(1.0F, sunBrightness(level));
      return (int)(darkness * steps);
   }

   // ================= начало пещерной карты =================

   public static int caveStart(ClientLevel level, double playerX, double playerY, double playerZ) {
      int worldMin = level.getMinY();
      int worldTop = level.getMaxY() - 1;
      int eyeY = (int)playerY + 1;
      if (eyeY > worldTop || eyeY < worldMin) {
         return NO_CAVE;
      }

      int x0 = (int)Math.floor(playerX);
      int z0 = (int)Math.floor(playerZ);
      BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
      int centreCeiling = NO_CAVE;
      for (int dz = -1; dz <= 1; dz++) {
         for (int dx = -1; dx <= 1; dx++) {
            int cx = x0 + dx;
            int cz = z0 + dz;
            ChunkAccess chunk = level.getChunk(cx >> 4, cz >> 4, ChunkStatus.FULL, false);
            boolean openSky = chunk == null || level.getBrightness(LightLayer.SKY, pos.set(cx, eyeY, cz)) >= FULL_SKY;
            if (openSky) {
               return NO_CAVE;
            }

            int surface = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, cx & 15, cz & 15);
            if (surface < worldMin) {
               return NO_CAVE;
            }

            int ceiling = firstCeilingAbove(level, pos, cx, cz, eyeY, Math.min(surface, worldTop));
            if (ceiling == NO_HEIGHT) {
               return NO_CAVE;
            }

            if (dx == 0 && dz == 0) {
               centreCeiling = ceiling;
            }
         }
      }

      return Math.min(centreCeiling, eyeY + 3);
   }

   /** Наименьшая высота из [from, to], где стоит настоящая крыша; NO_HEIGHT, если такой нет. */
   private static int firstCeilingAbove(ClientLevel level, BlockPos.MutableBlockPos pos, int x, int z, int from, int to) {
      for (int y = from; y <= to; y++) {
         if (isCeiling(level, pos.set(x, y, z))) {
            return y;
         }
      }

      return NO_HEIGHT;
   }

   /** Крышей не считаются пустота, лиственная масса, жидкость, ломающиеся от поршня и барьеры, а также просвечивающие блоки. */
   private static boolean isCeiling(ClientLevel level, BlockPos.MutableBlockPos at) {
      BlockState state = level.getBlockState(at);
      boolean notRoof = state.isAir()
         || state.is(Blocks.BARRIER)
         || state.is(BlockTags.LEAVES)
         || state.getBlock() instanceof LiquidBlock
         || state.getPistonPushReaction() == PushReaction.POPPED;
      return !notRoof && !BlockTone.info(state, level, at).translucent();
   }

   // ================= вход: чанки и сетка =================

   public int[][] computeTile(ShadeEnv env, ChunkAccess[] around, int chunkX, int chunkZ) {
      return this.computeGrid(env, this.chunkSource(env, around, chunkX, chunkZ), 16, -1);
   }

   public int[] computeChunk(ShadeEnv env, ChunkAccess[] around, int chunkX, int chunkZ, int only) {
      return this.computeGrid(env, this.chunkSource(env, around, chunkX, chunkZ), 16, only)[only];
   }

   private ColumnSource chunkSource(ShadeEnv env, ChunkAccess[] around, int chunkX, int chunkZ) {
      this.blend.bind(env.level(), around, chunkX, chunkZ);
      return new ChunkSource(env.level(), around, chunkX, chunkZ, this.blend);
   }

   public int[][] computeGrid(ShadeEnv env, ColumnSource src, int w, int only) {
      int stride = w + 1;
      int cells = w * w;
      // whole regions (2D map background) reuse this writer's arrays; chunk-sized grids stay fresh (callers keep them)
      boolean reuse = w >= 128;
      if (reuse && this.bigCells != cells) {
         this.bigCells = cells;
         this.bigHeights = new int[stride * stride];
         this.bigProfiles = new Profile[cells];
         this.bigFound = new boolean[cells];
         this.bigFirstY = new int[cells];
         this.bigPlane = new int[cells];
      }
      int[] heights = reuse ? this.bigHeights : new int[stride * stride];

      // проход 0: рамка (строка над сеткой с углом и столбец слева); без данных - метка NO_HEIGHT
      for (int lx = -1; lx < w; lx++) {
         heights[lx + 1] = this.frameHeight(env, src, lx, -1);
      }

      for (int lz = 0; lz < w; lz++) {
         heights[(lz + 1) * stride] = this.frameHeight(env, src, -1, lz);
      }

      // проход 1: профили колонок и их высоты
      Profile[] profiles = reuse ? this.bigProfiles : new Profile[cells];
      boolean[] found = reuse ? this.bigFound : new boolean[cells];
      int[] firstY = reuse ? this.bigFirstY : new int[cells];
      for (int lz = 0; lz < w; lz++) {
         for (int lx = 0; lx < w; lx++) {
            int cell = lz * w + lx;
            Profile profile = this.profileOf(env, src, lx, lz);
            profiles[cell] = profile;
            heights[(lz + 1) * stride + lx + 1] = heightOf(env, profile);
            found[cell] = profile.found();
            firstY[cell] = profile.firstY();
         }
      }

      // проход 2: уклоны по готовым высотам и покраска
      int[][] planes;
      if (reuse && only >= 0 && only < env.levels()) {
         // the region writer copies this plane out at once: reuse it (every cell is written below)
         planes = new int[env.levels()][];
         planes[only] = this.bigPlane;
      } else {
         planes = newPlanes(env.levels(), cells, only);
      }
      int emptyPixel = env.caveStart() != NO_CAVE ? CAVE_VOID_COLOR : VOID_COLOR;
      for (int lz = 0; lz < w; lz++) {
         for (int lx = 0; lx < w; lx++) {
            int cell = lz * w + lx;
            Profile profile = profiles[cell];
            if (profile.isNone()) {
               for (int[] plane : planes) {
                  if (plane != null) {
                     plane[cell] = emptyPixel;
                  }
               }

               continue;
            }

            int at = (lz + 1) * stride + lx + 1;
            int height = heights[at];
            int slopeN = slopeTo(height, heights[at - stride]);
            int slopeD = slopeTo(height, heights[at - stride - 1]);
            this.paint(env, src, profile, lx, lz, height, slopeN, slopeD, planes, cell);
         }
      }

      this.lastHeights = heights;
      this.lastFound = found;
      this.lastFirstY = firstY;
      return planes;
   }

   /** Плоскости результата: заполняется только запрошенный уровень (или все при only < 0), остальные null. */
   private static int[][] newPlanes(int levels, int cells, int only) {
      int[][] planes = new int[levels][];
      for (int i = 0; i < levels; i++) {
         planes[i] = only < 0 || only == i ? new int[cells] : null;
      }

      return planes;
   }

   private Profile profileOf(ShadeEnv env, ColumnSource src, int lx, int lz) {
      return src.has(lx, lz) ? new ColumnScan(env, src, lx, lz, this.probe).run() : Profile.NONE;
   }

   private int frameHeight(ShadeEnv env, ColumnSource src, int lx, int lz) {
      return src.has(lx, lz) ? heightOf(env, this.profileOf(env, src, lx, lz)) : NO_HEIGHT;
   }

   /** Разность высот с соседом, зажатая в байт; соседа нет - 0. Вычитание целое, с переполнением, зажим после него. */
   private static int slopeTo(int height, int neighbour) {
      return neighbour == NO_HEIGHT ? 0 : Math.clamp(height - neighbour, SLOPE_MIN, SLOPE_MAX);
   }

   /** Высота для теней и глубины: опорная, а под низким верхним блоком (ковёр, плита) на единицу ниже. */
   private static int heightOf(ShadeEnv env, Profile p) {
      boolean lowTop = p.found() && VoxyMapSettings.adjustHeightForShortBlocks()
         && BlockTone.info(p.top(), env.level(), BlockPos.ZERO).shortShape();
      return p.anchorY() - (lowTop ? 1 : 0);
   }

   // ================= каталоги и правила отбора =================

   /** Перечни блоков. Отдельный класс: реестры к его загрузке уже готовы. Состав перечней задан спецификацией (4.4, 4.5). */
   private static final class Catalog {
      /** Мелкий декор и стекло, которые на карте не рисуются совсем. */
      static final Set<Block> NEVER_DRAWN = Set.of(Blocks.GLASS, Blocks.GLASS_PANE, Blocks.SHORT_GRASS, Blocks.TORCH);
      /** Редстоун-детали без своего цвета карты, остающиеся видимыми. */
      static final Set<Block> REDSTONE_PLAIN = Set.of(Blocks.REDSTONE_TORCH, Blocks.REDSTONE_WIRE);
      /** Семейства блоков, которые целиком считаются цветами. */
      static final List<Class<? extends Block>> FLOWER_FAMILIES = List.of(FlowerBlock.class, PitcherCropBlock.class, TallFlowerBlock.class);

      private Catalog() {
      }

      static boolean isFlower(BlockState state) {
         Block block = state.getBlock();
         for (Class<? extends Block> family : FLOWER_FAMILIES) {
            if (family.isInstance(block)) {
               return true;
            }
         }

         return state.is(BlockTags.FLOWERS) && !state.is(BlockTags.LEAVES);
      }

      static boolean isRedstone(Block block) {
         return REDSTONE_PLAIN.contains(block) || block instanceof RepeaterBlock || block instanceof ComparatorBlock;
      }
   }

   /**
    * Причины пройти мимо блока, не записывая даже опорную высоту. Проверки независимы и без побочных
    * эффектов, поэтому порядок свободный; записаны по алфавиту.
    */
   private enum Dismissal {
      EMPTY_SPACE(s -> s.getBlock() instanceof AirBlock),
      FLOWER_SWITCHED_OFF(s -> !VoxyMapSettings.flowersDisplayed() && Catalog.isFlower(s)),
      INVISIBLE_MODEL(s -> s.getRenderShape() == RenderShape.INVISIBLE && !(s.getBlock() instanceof LiquidBlock)),
      NEVER_DRAWN(s -> Catalog.NEVER_DRAWN.contains(s.getBlock())),
      PLAIN_TALL_PLANT(s -> s.getBlock() instanceof DoublePlantBlock && !Catalog.isFlower(s));

      private static final Dismissal[] CHECKS = values();
      private final Predicate<BlockState> test;

      Dismissal(Predicate<BlockState> test) {
         this.test = test;
      }

      static boolean anyApplies(BlockState state) {
         for (Dismissal d : CHECKS) {
            if (d.test.test(state)) {
               return true;
            }
         }

         return false;
      }
   }

   /** Всё, что известно о блоке в момент оценки. */
   private record Sighting(ClientLevel level, BlockPos pos, BlockState state, BlockTone.Info info, boolean wet, boolean seeThrough) {
   }

   /** Причины отбросить блок после того, как опорная высота уже запомнена. Независимы, порядок свободный. */
   private enum Rejection {
      /** Блок без цвета карты не виден, если он не просвечивает и не редстоун. */
      COLOURLESS {
         @Override
         boolean applies(Sighting s) {
            return !s.seeThrough() && !Catalog.isRedstone(s.state().getBlock()) && mapColorArgb(s.state(), s.level(), s.pos()) == 0;
         }
      },
      /** Стекло-не-вода при выключенной настройке цветного стекла. */
      HIDDEN_STAINED_GLASS {
         @Override
         boolean applies(Sighting s) {
            return !s.wet() && s.info().translucent() && !VoxyMapSettings.stainedGlassDisplayed();
         }
      };

      private static final Rejection[] CHECKS = values();

      abstract boolean applies(Sighting s);

      static boolean anyApplies(Sighting s) {
         for (Rejection r : CHECKS) {
            if (r.applies(s)) {
               return true;
            }
         }

         return false;
      }
   }

   /** Цвет карты блока как непрозрачный ARGB; 0, если цвета нет, он нулевой или чтение упало. */
   private static int mapColorArgb(BlockState state, ClientLevel level, BlockPos pos) {
      try {
         MapColor color = state.getMapColor(level, pos);
         return color == null || color.col == 0 ? 0 : 0xFF000000 | color.col;
      } catch (Exception e) {
         return 0;
      }
   }

   /** Обычная вода/лава: блок того же класса, что и блок самой жидкости (затопленная плита или лестница - нет). */
   private static boolean isPlainFluidBlock(BlockState state, BlockState liquid) {
      return !(state.getBlock() instanceof AirBlock) && state.getBlock().getClass() == liquid.getBlock().getClass();
   }

   // ================= разбор колонки =================

   /** Прозрачный слой: состояние, где начался, свет над ним и накопленная толщина. */
   private static final class Layer {
      final BlockState state;
      final int topY;
      final int light;
      int size = 1;

      Layer(BlockState state, int topY, int light) {
         this.state = state;
         this.topY = topY;
         this.light = light;
      }
   }

   /** Стопка прозрачных слоёв колонки и правила её роста. */
   private static final class LayerStack {
      final List<Layer> layers = new ArrayList<>(MAX_LAYERS);
      private BlockState newest;

      /** Состояние совпало с последним созданным слоем: по спецификации оно считается продолжением, даже если само не прозрачно. */
      boolean continues(BlockState state) {
         return state == this.newest;
      }

      /** Толща над текущей высотой уже не меньше порога прыжка. */
      boolean deepBelowFirst(int y) {
         return !this.layers.isEmpty() && this.layers.get(0).topY - y >= LEAP_MIN_DEPTH;
      }

      /** Новый слой заводится, только если шаг не прыжок, слоёв меньше предела и состояние отличается от прошлого. */
      boolean opensNew(BlockState state, boolean leap) {
         return !leap && this.layers.size() < MAX_LAYERS && !this.continues(state);
      }

      void open(BlockState state, int y, int light) {
         this.layers.add(new Layer(state, y, light));
         this.newest = state;
      }

      void thicken(int by) {
         this.layers.get(this.layers.size() - 1).size += by;
      }
   }

   /** Итог разбора колонки; дальше всё считается только по нему. */
   private record Profile(boolean found, BlockState top, boolean lit, int anchorY, int firstY, int sky, List<Layer> layers, int solidLight) {
      static final Profile NONE = new Profile(false, null, false, 0, NO_HEIGHT, FULL_SKY, List.of(), 0);

      /** Колонки нет в источнике. */
      boolean isNone() {
         return this == NONE;
      }

      boolean covered() {
         return !this.layers.isEmpty();
      }
   }

   /** Что решено про блок. Только PASS_OVER не двигает опорную высоту. */
   private enum Fate {
      PASS_OVER, DISCARD, LAYER, SOLID;

      boolean movesAnchor() {
         return this != PASS_OVER;
      }
   }

   private record Ruling(Fate fate, BlockTone.Info info) {
      static final Ruling PASS_OVER = new Ruling(Fate.PASS_OVER, null);
      static final Ruling DISCARD = new Ruling(Fate.DISCARD, null);
   }

   /** Диапазон опроса: откуда начинать (с учётом крыши пещеры) и где закончить. */
   private record Window(int top, int bottom) {
   }

   /** Один шаг опроса: высота, сколько высот он закрывает и был ли это прыжок через однородную толщу. */
   private record Step(int y, int length, boolean leap) {
   }

   /** Обход одной колонки сверху вниз. */
   private static final class ColumnScan {
      private final ShadeEnv env;
      private final ColumnSource src;
      private final int lx;
      private final int lz;
      private final int gx;
      private final int gz;
      private final BlockPos.MutableBlockPos pos;
      private final LayerStack stack = new LayerStack();

      private int anchorY;
      private int firstY = NO_HEIGHT;
      private int sky = FULL_SKY;
      private BlockState top;
      private boolean lit;
      private int solidLight;

      ColumnScan(ShadeEnv env, ColumnSource src, int lx, int lz, BlockPos.MutableBlockPos pos) {
         this.env = env;
         this.src = src;
         this.lx = lx;
         this.lz = lz;
         this.gx = src.worldX(lx);
         this.gz = src.worldZ(lz);
         this.pos = pos;
      }

      Profile run() {
         Window window = this.window();
         boolean justLeapt = false;
         int y = window.top();
         while (y >= window.bottom()) {
            boolean leap = !justLeapt && this.stack.deepBelowFirst(y);
            int next = leap ? this.landingAfter(y, window.bottom()) : y - 1;
            if (this.visit(this.blockAt(y), new Step(y, y - next, leap))) {
               break;
            }

            justLeapt = leap;
            y = next;
         }

         return new Profile(this.top != null, this.top, this.lit, this.anchorY, this.firstY, this.sky, this.stack.layers, this.solidLight);
      }

      private BlockState blockAt(int y) {
         BlockState state = this.src.state(this.lx, y, this.lz);
         return state == null ? Blocks.AIR.defaultBlockState() : state;
      }

      /** Окно опроса. В пещере - от caveStart вниз на caveDepth, иначе от поверхности до дна мира. */
      private Window window() {
         int caveStart = this.env.caveStart();
         boolean cave = caveStart != NO_CAVE;
         int ceiling = cave ? caveStart : this.surfaceTop();
         ceiling = Math.min(ceiling, this.src.maxY() - 1);
         int bottom = cave ? ceiling + 1 - this.env.caveDepth() : this.src.minY();
         bottom = Math.max(bottom, this.src.minY());
         int top = cave && !this.env.cut() ? this.firstCavity(ceiling, bottom) : ceiling;
         return new Window(top, bottom);
      }

      private int surfaceTop() {
         int surface = this.src.surface(this.lx, this.lz);
         return surface >= this.src.minY() ? surface : this.src.sectionHeight();
      }

      /** Верхняя полость (воздух или жидкость) в пещерном окне: выше неё сплошная крыша, её не рисуем. */
      private int firstCavity(int from, int bottom) {
         for (int y = from; y >= bottom; y--) {
            BlockState state = this.blockAt(y);
            if (state.getBlock() instanceof AirBlock || !state.getFluidState().isEmpty()) {
               return y;
            }
         }

         return bottom - 1;
      }

      /** Куда приземлиться, прыгнув вниз из y: ближайшая клетка, которая обрывает однородную толщу; иначе под дном окна. */
      private int landingAfter(int y, int bottom) {
         int t = y - 1;
         while (t >= bottom && !this.breaksRun(this.blockAt(t))) {
            t--;
         }

         return t >= bottom ? t : bottom - 1;
      }

      /** Обрывает ли блок толщу: непрозрачная жидкость и непрозрачный блок - да, обычная прозрачная жидкость - нет. */
      private boolean breaksRun(BlockState state) {
         FluidState fluid = state.getFluidState();
         boolean wet = !fluid.isEmpty();
         if (wet && !BlockTone.translucentFluid(fluid)) {
            return true;
         }

         if (wet && isPlainFluidBlock(state, fluid.createLegacyBlock())) {
            return false;
         }

         return !BlockTone.info(state, this.env.level(), BlockPos.ZERO).translucent();
      }

      /** Рассматривает клетку; true, если колонка закрыта сплошным блоком. Жидкость идёт раньше самого блока. */
      private boolean visit(BlockState state, Step step) {
         FluidState fluid = state.getFluidState();
         if (fluid.isEmpty()) {
            return this.consider(state, null, step);
         }

         BlockState liquid = fluid.createLegacyBlock();
         if (this.consider(liquid, fluid, step)) {
            return true;
         }

         return !isPlainFluidBlock(state, liquid) && this.consider(state, null, step);
      }

      private boolean consider(BlockState state, FluidState fluid, Step step) {
         Ruling ruling = this.judge(state, fluid, step.y());
         Fate fate = ruling.fate();
         if (fate.movesAnchor()) {
            this.anchorY = step.y();
         }

         switch (fate) {
            case PASS_OVER, DISCARD:
               return false;
            case LAYER:
               this.noteFirst(step.y());
               this.addLayer(state, step);
               return false;
            default:
               this.noteFirst(step.y());
               this.top = state;
               this.lit = ruling.info().glowing();
               this.solidLight = this.lightAbove(step.y());
               return true;
         }
      }

      private Ruling judge(BlockState state, FluidState fluid, int y) {
         if (Dismissal.anyApplies(state)) {
            return Ruling.PASS_OVER;
         }

         Block block = state.getBlock();
         boolean wet = fluid != null || block instanceof LiquidBlock || block instanceof IceBlock;
         this.pos.set(this.gx, y, this.gz);
         BlockTone.Info info = BlockTone.info(state, this.env.level(), this.pos);
         boolean viaOwnMedium = fluid != null ? BlockTone.translucentFluid(fluid) : info.translucent();
         boolean seeThrough = (this.stack.continues(state) || viaOwnMedium) && (!wet || VoxyMapSettings.waterTransparency());
         if (Rejection.anyApplies(new Sighting(this.env.level(), this.pos, state, info, wet, seeThrough))) {
            return Ruling.DISCARD;
         }

         return new Ruling(seeThrough ? Fate.LAYER : Fate.SOLID, info);
      }

      /** Самый верхний принятый блок: запоминаем его высоту, а в пещере при включённом свете - и небо над ним. */
      private void noteFirst(int y) {
         if (this.firstY != NO_HEIGHT) {
            return;
         }

         this.firstY = y;
         if (this.env.lighting() && this.env.caveStart() != NO_CAVE) {
            this.sky = this.src.skyLight(this.lx, y + 1, this.lz);
         }
      }

      private int lightAbove(int y) {
         return this.env.lighting() ? this.src.blockLight(this.lx, y + 1, this.lz) : 0;
      }

      private void addLayer(BlockState state, Step step) {
         if (this.stack.opensNew(state, step.leap())) {
            this.stack.open(state, step.y(), this.lightAbove(step.y()));
         } else {
            this.stack.thicken(step.length());
         }
      }
   }

   // ================= цвет по профилю =================

   /** Три канала без верхнего предела: после подъёма свечения они могут стать больше 255. */
   private record Rgb(int r, int g, int b) {
      static Rgb of(int argb) {
         return new Rgb((argb >> 16) & 0xFF, (argb >> 8) & 0xFF, argb & 0xFF);
      }

      /** Светлит тёмный цвет до суммы каналов 407; светлый оставляет как есть. */
      Rgb lifted() {
         float k = Math.max(1.0F, (float)GLOW_CHANNEL_SUM / Math.max(1, this.r + this.g + this.b));
         return new Rgb((int)(this.r * k), (int)(this.g * k), (int)(this.b * k));
      }
   }

   /** Итог прозрачных слоёв: оставшееся пропускание, подложка по каналам, небесный свет под ними. */
   private record Veil(float pass, int r, int g, int b, int sky) {
   }

   /** Множители каналов от склона и глубины. */
   private record Gain(float r, float g, float b) {
      static final Gain UNIT = new Gain(1.0F, 1.0F, 1.0F);

      Gain times(float k) {
         return new Gain(this.r * k, this.g * k, this.b * k);
      }
   }

   /** Яркость и поправка одного уровня. */
   private record Shading(float bright, float post) {
   }

   private static float skyShare(int levels, int level) {
      return level <= 0 ? 1.0F : (levels - 1.0F - level) / (levels - 1.0F);
   }

   private static float shine(float skyPart, int blockLight) {
      return (LIGHT_BASE + Math.max(skyPart, (float)blockLight)) / LIGHT_SPAN;
   }

   /** Яркость на уровне level по таблице уровней. */
   private static float shineAtLevel(ShadeEnv env, int sky, int level, int blockLight) {
      return shine(skyShare(env.levels(), level) * sky, blockLight);
   }

   /** Яркость мира с единственным уровнем. */
   private static float shineSingle(ShadeEnv env, int blockLight) {
      return shine(env.singleLevelBrightness() * 15.0F, blockLight);
   }

   /** Выбор по числу уровней: больше одного - таблица, один - единственная яркость. */
   private static float shineByLevels(ShadeEnv env, int sky, int level, int blockLight) {
      return env.levels() != 1 ? shineAtLevel(env, sky, level, blockLight) : shineSingle(env, blockLight);
   }

   private static int addWeighted(int acc, int channel, float weight) {
      return (int)(acc + channel * weight);
   }

   /** Альфа слоя, у которого цвет её не задаёт. */
   private static float defaultAlpha(Block block) {
      if (block instanceof LiquidBlock) {
         return 0.75F;
      }

      return block instanceof IceBlock ? 0.85F : 0.5F;
   }

   private static int tintedChannel(int base, int tint, int shift) {
      return (int)(((tint >> shift) & 0xFF) * (((base >> shift) & 0xFF) / 255.0F));
   }

   /** Окраска цвета c цветом биома; нет окраски или она белая - цвет прежний, альфа всегда остаётся. */
   private static int biomeTinted(int c, BlockState state, BlockTone.Info info, BlockPos pos, BlockAndTintGetter tint) {
      int tc = BlockTone.tintColor(state, info, tint, pos);
      if (tc == -1 || (tc & 0xFFFFFF) == 0xFFFFFF) {
         return c;
      }

      return (c & 0xFF000000) | tintedChannel(c, tc, 16) << 16 | tintedChannel(c, tc, 8) << 8 | tintedChannel(c, tc, 0);
   }

   private void paint(ShadeEnv env, ColumnSource src, Profile p, int lx, int lz, int height, int slopeN, int slopeD, int[][] planes, int cell) {
      int gx = src.worldX(lx);
      int gz = src.worldZ(lz);
      BlockAndTintGetter tint = src.tint(lx, lz);

      Veil veil = this.veil(env, p, gx, gz, tint);
      Rgb base = this.baseColour(env, p, gx, gz, tint);
      Gain gain = slopeGain(env, p, slopeN, slopeD).times(depthFactor(env, src, p, height));
      int skyBelow = p.found() ? veil.sky() : FULL_SKY;

      for (int i = 0; i < planes.length; i++) {
         if (planes[i] == null) {
            continue;
         }

         Shading shading = shadingAt(env, p, skyBelow, i);
         int red = channelOut(base.r(), shading.bright(), gain.r(), veil.pass(), veil.r(), shading.post());
         int green = channelOut(base.g(), shading.bright(), gain.g(), veil.pass(), veil.g(), shading.post());
         int blue = channelOut(base.b(), shading.bright(), gain.b(), veil.pass(), veil.b(), shading.post());
         planes[i][cell] = 0xFF000000 | red << 16 | green << 8 | blue;
      }
   }

   private static int channelOut(int base, float bright, float gain, float pass, int under, float post) {
      return Math.min(255, (int)((base * bright * gain * pass + under) * post));
   }

   /** Яркость блока и поправка за слоями на уровне level. Светящийся блок не темнеет; без блока и слоёв яркость 1. */
   private static Shading shadingAt(ShadeEnv env, Profile p, int skyBelow, int level) {
      float bright;
      if (p.lit()) {
         bright = 1.0F;
      } else if (p.covered()) {
         bright = shineAtLevel(env, skyBelow, 0, p.solidLight());
      } else {
         bright = p.found() ? shineByLevels(env, skyBelow, level, p.solidLight()) : 1.0F;
      }

      float post = p.covered() ? shineByLevels(env, p.sky(), level, p.layers().get(0).light) : 1.0F;
      return new Shading(bright, post);
   }

   /** Слои сверху вниз: подложка копится, пропускание и небо убывают. */
   private Veil veil(ShadeEnv env, Profile p, int gx, int gz, BlockAndTintGetter tint) {
      float pass = 1.0F;
      int ur = 0;
      int ug = 0;
      int ub = 0;
      int sky = p.covered() ? FULL_SKY : p.sky();
      int y = p.firstY();
      for (Layer layer : p.layers()) {
         BlockState state = layer.state;
         this.probe.set(gx, y, gz);
         BlockTone.Info info = BlockTone.info(state, env.level(), this.probe);
         int c = biomeTinted(info.argb(), state, info, this.probe, tint);
         float alpha = ((c >>> 24) & 0xFF) / 255.0F;
         if (alpha == 0.0F) {
            alpha = defaultAlpha(state.getBlock());
         }

         Rgb rgb = info.glowing() ? Rgb.of(c).lifted() : Rgb.of(c);
         float bright = env.lighting() ? shineAtLevel(env, sky, 0, layer.light) : shineSingle(env, layer.light);
         float cover = alpha * bright;
         float weight = pass * cover;
         ur = addWeighted(ur, rgb.r(), weight);
         ug = addWeighted(ug, rgb.g(), weight);
         ub = addWeighted(ub, rgb.b(), weight);
         pass = pass * (1.0F - cover);
         sky = Math.max(0, sky - state.getLightDampening() * layer.size);
         y -= layer.size;
      }

      return new Veil(pass, ur, ug, ub, sky);
   }

   /** Цвет самого блока под слоями; без блока - пустота (в пещере чёрная). */
   private Rgb baseColour(ShadeEnv env, Profile p, int gx, int gz, BlockAndTintGetter tint) {
      if (!p.found()) {
         return Rgb.of(env.caveStart() != NO_CAVE ? 0 : VOID_COLOR);
      }

      this.probe.set(gx, p.anchorY(), gz);
      int argb = VoxyMapSettings.minimapColors() == VoxyMapSettings.MinimapColors.CLASSIC
         ? mapColorArgb(p.top(), env.level(), this.probe)
         : 0;
      if (argb == 0) {
         BlockTone.Info info = BlockTone.info(p.top(), env.level(), this.probe);
         argb = biomeTinted(info.argb(), p.top(), info, this.probe, tint);
      }

      Rgb rgb = Rgb.of(argb);
      return p.lit() ? rgb.lifted() : rgb;
   }

   /** Затемнение с глубиной. В срезе - по расстоянию до caveStart, иначе мягкий зажим 0.9..1. */
   private static float depthFactor(ShadeEnv env, ColumnSource src, Profile p, int height) {
      if (!p.found() || p.lit() || !(env.cut() || VoxyMapSettings.terrainDepth())) {
         return 1.0F;
      }

      int caveStart = env.caveStart();
      if (env.cut()) {
         float below = Math.clamp((caveStart - height) / 40.0F, 0.0F, 1.0F);
         return 1.0F - 0.55F * below;
      }

      float raw;
      if (caveStart != NO_CAVE) {
         int floor = Math.max(src.minY(), caveStart + 1 - env.caveDepth());
         raw = 0.7F + 0.3F * (height - floor) / (float)Math.max(1, caveStart - floor);
      } else {
         raw = height / 63.0F;
      }

      return Math.clamp(raw, 0.9F, 1.0F);
   }

   /** Множители каналов от склона; без блока или при выключенных склонах это единицы. */
   private static Gain slopeGain(ShadeEnv env, Profile p, int slopeN, int slopeD) {
      VoxyMapSettings.TerrainSlopes mode = VoxyMapSettings.terrainSlopes();
      if (!p.found() || mode == VoxyMapSettings.TerrainSlopes.OFF) {
         return Gain.UNIT;
      }

      if (mode == VoxyMapSettings.TerrainSlopes.LEGACY) {
         float k = slopeN > 0 ? 1.12F : (slopeN < 0 ? 0.88F : 1.0F);
         return new Gain(k, k, k);
      }

      boolean lit = p.lit();
      float shadowWeight = lit ? 0.0F : 0.2F;
      float flatLight = lit ? 1.0F : 0.5F;
      float peakLight = lit ? 0.22222224F : 0.6666667F;
      float white = flatLight + directShare(slopeN, slopeD, peakLight);
      return new Gain(env.shadowR() * shadowWeight + white, env.shadowG() * shadowWeight + white, env.shadowB() * shadowWeight + white);
   }

   /**
    * Доля прямого света от склона. Склон вниз к северу даёт 0. Случай «оба уклона равны 1» задан явно как полный пик:
    * плавающий расчёт в этой точке дал бы значение чуть меньше единицы.
    */
   private static float directShare(int slopeN, int slopeD, float peak) {
      if (slopeN < 0) {
         return 0.0F;
      }

      if (slopeN == 1 && slopeD == 1) {
         return peak;
      }

      int across = slopeN - slopeD;
      float lin = (float)(1 + slopeN);
      float length = (float)Math.sqrt((float)(across * across + 1 + slopeN * slopeN));
      float cos = (float)(lin / length / Math.sqrt(2.0));
      if (cos == 1.0F) {
         return peak;
      }

      return cos > 0.0F ? cos * peak * 0.88388F : 0.0F;
   }

   // ================= источник колонок из чанков =================

   private static final class ChunkSource implements ColumnSource {
      private final ClientLevel level;
      private final ChunkAccess center;
      /** Соседи в порядке: центр, запад, север, северо-запад (индекс = 2 за lz < 0 и 1 за lx < 0). */
      private final ChunkAccess[] quadrants;
      private final int baseX;
      private final int baseZ;
      private final BiomeBlend blend;
      private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

      ChunkSource(ClientLevel level, ChunkAccess[] around, int chunkX, int chunkZ, BiomeBlend blend) {
         this.level = level;
         this.center = around[4];
         this.quadrants = new ChunkAccess[] {around[4], around[3], around[1], around[0]};
         this.baseX = chunkX << 4;
         this.baseZ = chunkZ << 4;
         this.blend = blend;
      }

      private ChunkAccess chunkFor(int lx, int lz) {
         return this.quadrants[(lz < 0 ? 2 : 0) + (lx < 0 ? 1 : 0)];
      }

      @Override
      public boolean has(int lx, int lz) {
         return this.chunkFor(lx, lz) != null;
      }

      @Override
      public BlockState state(int lx, int y, int lz) {
         ChunkAccess chunk = this.chunkFor(lx, lz);
         if (chunk == null) {
            return Blocks.AIR.defaultBlockState();
         }

         return chunk.getBlockState(this.pos.set(lx & 15, y, lz & 15));
      }

      @Override
      public int surface(int lx, int lz) {
         ChunkAccess chunk = this.chunkFor(lx, lz);
         return chunk == null ? NO_HEIGHT : chunk.getHeight(Heightmap.Types.WORLD_SURFACE, lx & 15, lz & 15);
      }

      /** Верхняя клетка самой высокой непустой секции центрального чанка; 0, если все секции пусты. */
      @Override
      public int sectionHeight() {
         LevelChunkSection[] sections = this.center.getSections();
         for (int i = sections.length - 1; i >= 0; i--) {
            if (!sections[i].hasOnlyAir()) {
               return this.center.getMinY() + (i << 4) + 15;
            }
         }

         return 0;
      }

      @Override
      public int blockLight(int lx, int y, int lz) {
         return this.level.getBrightness(LightLayer.BLOCK, new BlockPos(this.baseX + lx, y, this.baseZ + lz));
      }

      @Override
      public int skyLight(int lx, int y, int lz) {
         return this.level.getBrightness(LightLayer.SKY, new BlockPos(this.baseX + lx, y, this.baseZ + lz));
      }

      @Override
      public int minY() {
         return this.level.getMinY();
      }

      @Override
      public int maxY() {
         return this.level.getMaxY();
      }

      @Override
      public int baseX() {
         return this.baseX;
      }

      @Override
      public int baseZ() {
         return this.baseZ;
      }

      @Override
      public BlockAndTintGetter tint(int lx, int lz) {
         return this.blend;
      }
   }
}
