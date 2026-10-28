package dev.aell.voxymapaddon.client.map;

import com.mojang.blaze3d.platform.NativeImage;
import dev.aell.voxymapaddon.client.VoxyMapClient;
import dev.aell.voxymapaddon.client.mixin.SpriteContentsAccessor;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

final class MinimapBlockColors {
   private static final double WATER_BRIGHTNESS = 0.78;
   private static final long MODEL_SEED = 42L;
   private static final Map<BlockState, MinimapBlockColors.Sample> SAMPLES = new ConcurrentHashMap<>();
   private static volatile BlockStateModelSet sampledModels;
   private static volatile boolean disabled;

   private MinimapBlockColors() {
   }

   static int blockColor(Level level, BlockState state, BlockPos pos) {
      if (disabled) {
         return 0;
      } else {
         try {
            MinimapBlockColors.Sample sample = sample(state);
            if (sample.argb() == 0) {
               return 0;
            } else if (sample.tintIndex() >= 0 && level instanceof BlockAndTintGetter tintGetter) {
               BlockTintSource source = Minecraft.getInstance().getBlockColors().getTintSource(state, sample.tintIndex());
               return source == null ? sample.argb() : MapColorMath.multiply(sample.argb(), source.colorInWorld(state, tintGetter, pos));
            } else {
               return sample.argb();
            }
         } catch (LinkageError | RuntimeException var6) {
            disable(var6);
            return 0;
         }
      }
   }

   static int waterColor(Level level, BlockPos pos) {
      if (!disabled && level instanceof BlockAndTintGetter tintGetter) {
         try {
            return MapColorMath.scale(0xFF000000 | BiomeColors.getAverageWaterColor(tintGetter, pos), 0.78);
         } catch (LinkageError | RuntimeException var4) {
            disable(var4);
            return 0;
         }
      } else {
         return 0;
      }
   }

   static BlockStateModelSet loadedModels(Minecraft minecraft) {
      try {
         return minecraft.getModelManager().getBlockStateModelSet();
      } catch (NullPointerException var2) {
         return null;
      }
   }

   private static MinimapBlockColors.Sample sample(BlockState state) {
      BlockStateModelSet models = loadedModels(Minecraft.getInstance());
      if (models == null) {
         return MinimapBlockColors.Sample.NONE;
      } else {
         if (models != sampledModels) {
            SAMPLES.clear();
            sampledModels = models;
         }

         MinimapBlockColors.Sample cached = SAMPLES.get(state);
         if (cached != null) {
            return cached;
         } else {
            MinimapBlockColors.Sample sampled = sampleModel(models.get(state));
            SAMPLES.put(state, sampled);
            return sampled;
         }
      }
   }

   private static MinimapBlockColors.Sample sampleModel(BlockStateModel model) {
      if (model == null) {
         return MinimapBlockColors.Sample.NONE;
      } else {
         List<BlockStateModelPart> parts = new ArrayList<>();
         model.collectParts(RandomSource.create(42L), parts);
         BakedQuad quad = topQuad(parts);
         if (quad != null) {
            int argb = averageOf(quad.materialInfo().sprite());
            if (argb != 0) {
               return new MinimapBlockColors.Sample(argb, quad.materialInfo().isTinted() ? quad.materialInfo().tintIndex() : -1);
            }
         }

         int particle = averageOf(model.particleMaterial().sprite());
         return particle == 0 ? MinimapBlockColors.Sample.NONE : new MinimapBlockColors.Sample(particle, -1);
      }
   }

   private static BakedQuad topQuad(List<BlockStateModelPart> parts) {
      for (BlockStateModelPart part : parts) {
         List<BakedQuad> up = part.getQuads(Direction.UP);
         if (!up.isEmpty()) {
            return up.getFirst();
         }
      }

      BakedQuad fallback = null;

      for (BlockStateModelPart partx : parts) {
         for (BakedQuad quad : partx.getQuads(null)) {
            if (quad.direction() == Direction.UP) {
               return quad;
            }

            if (fallback == null) {
               fallback = quad;
            }
         }
      }

      return fallback;
   }

   private static int averageOf(TextureAtlasSprite sprite) {
      if (sprite == null) {
         return 0;
      } else {
         // читаем картинку под замком: перезагрузка ресурсов закрывает спрайт только когда читателей нет
         SpriteReadLock.LOCK.readLock().lock();
         try {
            SpriteContents contents = sprite.contents();
            NativeImage image = ((SpriteContentsAccessor)contents).getVoxymapOriginalImage();
            if (image == null) {
               return 0;
            }

            int width = Math.min(contents.width(), image.getWidth());
            int height = Math.min(contents.height(), image.getHeight());
            int[] pixels = new int[width * height];
            for (int y = 0; y < height; y++) {
               for (int x = 0; x < width; x++) {
                  pixels[y * width + x] = image.getPixel(x, y);
               }
            }

            return MapColorMath.averageArgb(pixels);
         } finally {
            SpriteReadLock.LOCK.readLock().unlock();
         }
      }
   }

   private static void disable(Throwable cause) {
      if (!disabled) {
         disabled = true;
         VoxyMapClient.LOGGER.warn("[VoxyMap] Texture colours for the minimap are unavailable, using map colours", cause);
      }
   }

   private record Sample(int argb, int tintIndex) {
      static final MinimapBlockColors.Sample NONE = new MinimapBlockColors.Sample(0, -1);
   }
}
