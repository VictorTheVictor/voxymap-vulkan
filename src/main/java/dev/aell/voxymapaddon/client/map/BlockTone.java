package dev.aell.voxymapaddon.client.map;

import com.mojang.blaze3d.platform.NativeImage;
import dev.aell.voxymapaddon.client.mixin.SpriteContentsAccessor;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.OptionalInt;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.UnaryOperator;
import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.AirBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.TransparentBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Что карте нужно знать о блоке: средний цвет верхней грани, индекс окраски, просвечивает ли он, светится ли,
 * низкая ли у него форма. Считается один раз на состояние и лежит в кэше.
 * Числовые пороги ниже заданы спецификацией docs/cleanroom/SPEC-terrain-color.md (разделы 1 и 7); они подобраны так,
 * чтобы картинка совпадала с эталонной, и самостоятельными решениями этого класса не являются.
 */
public final class BlockTone {
   public record Info(int argb, int tintIndex, boolean translucent, boolean glowing, boolean shortShape, TextureAtlasSprite top) {
   }

   /** Результат поиска цвета: сам цвет, индекс окраски, спрайт грани и прозрачность слоя модели. */
   private record Face(int argb, int tintIndex, TextureAtlasSprite top, boolean layerTranslucent) {
      static final Face NONE = new Face(0, -1, null, false);

      boolean colourless() {
         return this.argb == 0;
      }
   }

   /** Вектор в горизонтальной плоскости. */
   private record Flat(float x, float z) {
      float crossWith(Flat other) {
         return this.x * other.z - this.z * other.x;
      }
   }

   /** Позиция отсчёта в пикселях исходной картинки. */
   private record Cell(int x, int y) {
   }

   /** Суммы каналов по годным отсчётам текстуры. */
   private static final class Tally {
      private long alpha;
      private long red;
      private long green;
      private long blue;
      private int taken;

      void take(int pixel) {
         this.alpha += pixel >>> 24;
         this.red += (pixel >> 16) & 0xFF;
         this.green += (pixel >> 8) & 0xFF;
         this.blue += pixel & 0xFF;
         this.taken++;
      }

      /** Среднее ARGB по взятым отсчётам; пусто, если ни одного не взято. Нулевой средний цвет даёт 0 (альфа не учитывается). */
      OptionalInt mean() {
         if (this.taken == 0) {
            return OptionalInt.empty();
         }

         int r = (int)(this.red / this.taken);
         int g = (int)(this.green / this.taken);
         int b = (int)(this.blue / this.taken);
         if ((r | g | b) == 0) {
            return OptionalInt.of(0);
         }

         return OptionalInt.of((int)(this.alpha / this.taken) << 24 | r << 16 | g << 8 | b);
      }
   }

   /** Отсчёт годен, если его альфа строго выше этого порога. */
   private static final int SAMPLE_ALPHA_FLOOR = 10;
   /** Шаг сетки отсчётов не больше этого. */
   private static final int SAMPLE_STEP_CEILING = 4;
   /** Делитель стороны текстуры при выборе шага сетки. */
   private static final int SAMPLE_STEP_DIVISOR = 8;
   /** Слой модели с альфой цвета не выше этой считается просвечивающим. */
   private static final int CLEAR_ALPHA_CEILING = 240;
   /** Верх формы строго ниже этой отметки - блок низкий. */
   private static final double LOW_SHAPE_TOP = 0.25;
   private static final int NO_TINT = -1;

   private static final ConcurrentHashMap<BlockState, Info> BLOCK_CACHE = new ConcurrentHashMap<>();
   private static final ConcurrentHashMap<FluidState, Boolean> FLUID_CACHE = new ConcurrentHashMap<>();
   private static volatile Object cachedModelSet;
   /** Зерно генератора выбора варианта модели; у каждого потока свой генератор стартует с него. */
   private static final long VARIANT_SEED = 0L;
   /** Генератор на поток: стартует с VARIANT_SEED и дальше живёт в потоке, состояние между вызовами сохраняется. */
   private static final ThreadLocal<RandomSource> VARIANT_RANDOM = ThreadLocal.withInitial(BlockTone::seededVariantRandom);

   private BlockTone() {
   }

   private static RandomSource seededVariantRandom() {
      return RandomSource.create(VARIANT_SEED);
   }

   public static Info info(BlockState state, BlockGetter world, BlockPos pos) {
      forgetIfModelsReloaded();
      Info cached = BLOCK_CACHE.get(state);
      if (cached != null) {
         return cached;
      }

      Info fresh = build(state, world, pos);
      BLOCK_CACHE.put(state, fresh);
      return fresh;
   }

   public static boolean translucentFluid(FluidState fluid) {
      Boolean cached = FLUID_CACHE.get(fluid);
      if (cached != null) {
         return cached;
      }

      boolean fresh = Minecraft.getInstance().getModelManager().getFluidStateModelSet().get(fluid).layer().translucent();
      FLUID_CACHE.put(fluid, fresh);
      return fresh;
   }

   /** Цвет окраски блока в точке; -1, если окрашивать нечем или источник упал. */
   public static int tintColor(BlockState state, Info info, BlockAndTintGetter blended, BlockPos pos) {
      BlockTintSource source = tintSourceOf(state, info);
      if (source == null) {
         return NO_TINT;
      }

      try {
         return source.colorInWorld(state, blended, pos);
      } catch (RuntimeException | LinkageError e) {
         return NO_TINT;
      }
   }

   /** Жидкость берёт источник из своей модели, остальные блоки - по индексу окраски. */
   private static BlockTintSource tintSourceOf(BlockState state, Info info) {
      Minecraft game = Minecraft.getInstance();
      if (state.getBlock() instanceof LiquidBlock) {
         FluidState fluid = state.getFluidState();
         return fluid.isEmpty() ? null : game.getModelManager().getFluidStateModelSet().get(fluid).tintSource();
      }

      int index = info.tintIndex();
      return index < 0 ? null : game.getBlockColors().getTintSource(state, index);
   }

   // ---- сброс кэшей ----

   /** После перезагрузки ресурсов набор моделей другой объект: обе таблицы теряют силу. */
   private static void forgetIfModelsReloaded() {
      Object current = Minecraft.getInstance().getModelManager().getBlockStateModelSet();
      if (current != cachedModelSet) {
         BLOCK_CACHE.clear();
         FLUID_CACHE.clear();
         cachedModelSet = current;
      }
   }

   // ---- сборка Info ----

   private static Info build(BlockState state, BlockGetter world, BlockPos pos) {
      BlockStateModel model = Minecraft.getInstance().getModelManager().getBlockStateModelSet().get(state);
      Face face = resolveFace(state, world, pos, model);
      boolean translucent = clearByKind(state) || model == null || partlyClear(face);
      boolean glowing = state.getLightEmission() > 0;
      return new Info(face.argb(), face.tintIndex(), translucent, glowing, isLowShape(state, world, pos), face.top());
   }

   /** Источники цвета по убыванию точности; берётся первый, давший ненулевой цвет. */
   private static Face resolveFace(BlockState state, BlockGetter world, BlockPos pos, BlockStateModel model) {
      UnaryOperator<Face> byMap = prev -> fromMapColor(state, world, pos, prev);
      List<UnaryOperator<Face>> stages = model == null
         ? List.of(byMap)
         : List.of(prev -> fromTopQuad(model), prev -> fromParticle(model, prev), byMap);
      Face face = Face.NONE;
      for (UnaryOperator<Face> stage : stages) {
         if (!face.colourless()) {
            break;
         }

         face = stage.apply(face);
      }

      return face;
   }

   private static Face fromTopQuad(BlockStateModel model) {
      BakedQuad quad = largestUpwardQuad(model);
      if (quad == null) {
         return Face.NONE;
      }

      TextureAtlasSprite sprite = quad.materialInfo().sprite();
      return new Face(averageColor(sprite), quad.materialInfo().tintIndex(), sprite, quad.materialInfo().layer().translucent());
   }

   /** Запасной вариант: спрайт частицы, окраска по индексу 0. */
   private static Face fromParticle(BlockStateModel model, Face prev) {
      TextureAtlasSprite sprite = model.particleMaterial().sprite();
      return new Face(averageColor(sprite), 0, sprite, prev.layerTranslucent());
   }

   /** Последний вариант: цвет карты ванильного блока, без окраски. Исключения не глотаются. */
   private static Face fromMapColor(BlockState state, BlockGetter world, BlockPos pos, Face prev) {
      MapColor map = state.getMapColor(world, pos);
      int argb = map == MapColor.NONE ? 0 : 0xFF000000 | map.col;
      return new Face(argb, NO_TINT, prev.top(), prev.layerTranslucent());
   }

   /** Воздух и стеклоподобные блоки просвечивают по своему виду, цвет им для этого не нужен. */
   private static boolean clearByKind(BlockState state) {
      return state.getBlock() instanceof AirBlock || state.getBlock() instanceof TransparentBlock;
   }

   private static boolean partlyClear(Face face) {
      return face.layerTranslucent() && (face.argb() >>> 24) <= CLEAR_ALPHA_CEILING;
   }

   private static boolean isLowShape(BlockState state, BlockGetter world, BlockPos pos) {
      if (state.getBlock() instanceof AirBlock || state.getBlock() instanceof LiquidBlock) {
         return false;
      }

      try {
         VoxelShape shape = state.getShape(world, pos);
         return !shape.isEmpty() && shape.max(Direction.Axis.Y) < LOW_SHAPE_TOP;
      } catch (RuntimeException e) {
         return false;
      }
   }

   // ---- верхняя грань ----

   /** Квадраты, смотрящие вверх, по частям модели: в каждой сначала привязанные к грани UP, затем свободные с направлением UP. */
   private static List<BakedQuad> upwardQuads(BlockStateModel model) {
      List<BlockStateModelPart> parts = new ArrayList<>();
      model.collectParts(VARIANT_RANDOM.get(), parts);
      List<BakedQuad> quads = new ArrayList<>();
      for (BlockStateModelPart part : parts) {
         quads.addAll(part.getQuads(Direction.UP));
         for (BakedQuad loose : part.getQuads(null)) {
            if (loose.direction() == Direction.UP) {
               quads.add(loose);
            }
         }
      }

      return quads;
   }

   /** Порядок квадратов по площади в плане. */
   private static final Comparator<BakedQuad> BY_PLAN_AREA = Comparator.comparingDouble(BlockTone::planArea);

   /**
    * Квадрат с наибольшей площадью в плане. Правило ничьей: при равной площади выигрывает квадрат,
    * встретившийся раньше в обходе upwardQuads (заменяет лишь строго больший).
    */
   private static BakedQuad largestUpwardQuad(BlockStateModel model) {
      BakedQuad best = null;
      for (BakedQuad quad : upwardQuads(model)) {
         if (best == null || BY_PLAN_AREA.compare(quad, best) > 0) {
            best = quad;
         }
      }

      return best;
   }

   private static Flat diagonal(BakedQuad quad, int from, int to) {
      return new Flat(quad.position(to).x() - quad.position(from).x(), quad.position(to).z() - quad.position(from).z());
   }

   /** Половина модуля векторного произведения диагоналей, спроектированных на плоскость XZ. */
   private static float planArea(BakedQuad quad) {
      return Math.abs(diagonal(quad, 0, 2).crossWith(diagonal(quad, 1, 3))) * 0.5F;
   }

   // ---- средний цвет текстуры ----

   private static boolean countsAsSample(int pixel) {
      return (pixel >>> 24) > SAMPLE_ALPHA_FLOOR;
   }

   /** Исходная картинка спрайта до сборки атласа; null, если её нет. */
   private static NativeImage originalOf(TextureAtlasSprite sprite) {
      return sprite == null ? null : ((SpriteContentsAccessor)sprite.contents()).getVoxymapOriginalImage();
   }

   /** Позиции разреженной квадратной сетки отсчётов, строка за строкой; пусто для пустой картинки. */
   private static List<Cell> gridCells(int size) {
      if (size <= 0) {
         return List.of();
      }

      int step = Math.max(1, Math.min(SAMPLE_STEP_CEILING, size / SAMPLE_STEP_DIVISOR));
      int count = size / step;
      List<Cell> cells = new ArrayList<>(count * count);
      for (int row = 0; row < count; row++) {
         for (int col = 0; col < count; col++) {
            cells.add(new Cell(col * step, row * step));
         }
      }

      return cells;
   }

   /** Среднее по годным отсчётам; пусто, если ни один не годен. */
   private static OptionalInt weightedMean(NativeImage image, List<Cell> cells) {
      Tally tally = new Tally();
      for (Cell cell : cells) {
         int pixel = image.getPixel(cell.x(), cell.y());
         if (countsAsSample(pixel)) {
            tally.take(pixel);
         }
      }

      return tally.mean();
   }

   /** Среднее по разреженной квадратной сетке; 0, если картинки нет, отсчётов нет или среднее чёрное. */
   private static int averageColor(TextureAtlasSprite sprite) {
      // читаем картинку под замком: перезагрузка ресурсов закрывает спрайт только когда читателей нет
      SpriteReadLock.LOCK.readLock().lock();
      try {
         NativeImage image = originalOf(sprite);
         if (image == null) {
            return 0;
         }

         List<Cell> cells = gridCells(Math.min(image.getWidth(), image.getHeight()));
         return weightedMean(image, cells).orElse(0);
      } finally {
         SpriteReadLock.LOCK.readLock().unlock();
      }
   }
}
