package dev.aell.voxymapaddon.client.map;

import com.mojang.blaze3d.platform.NativeImage;
import dev.aell.voxymapaddon.client.VoxyMapClient;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.AdultAndBabyModelPair;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import dev.aell.voxymapaddon.client.compat.DynamicTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.entity.LivingEntity;

public final class MobHeadIcons {
   private static final int MAX_ICONS = 512;
   private static final int UPLOADS_PER_TICK = 6;
   private static final Map<Identifier, MobHeadIcons.Entry> ENTRIES = new HashMap<>();
   private static final Map<Class<?>, Boolean> SINGLE_MODEL_RENDERER = new HashMap<>();
   private static int nextIconId;
   private static boolean failureLogged;
   private static BlockStateModelSet loadedModels;

   private MobHeadIcons() {
   }

   public static boolean learning() {
      return VoxyMapSettings.mobsEnabled();
   }

   public static void learnFromRender(LivingEntityRenderer<?, ?, ?> renderer, LivingEntityRenderState state) {
      try {
         Identifier texture = textureOf(renderer, state);
         if (texture != null && !ENTRIES.containsKey(texture)) {
            request(texture, renderer.getModel());
         }
      } catch (LinkageError | RuntimeException var3) {
         logOnce(var3);
      }
   }

   static MobHeadIcons.Face faceOf(Minecraft minecraft, LivingEntity entity) {
      try {
         if (minecraft.getEntityRenderDispatcher().getRenderer(entity) instanceof LivingEntityRenderer<?, ?, ?> livingRenderer) {
            Identifier texture = textureOf(livingRenderer, createState(livingRenderer, entity));
            if (texture == null) {
               return null;
            } else {
               MobHeadIcons.Entry entry = ENTRIES.get(texture);
               if (entry == null && isSingleModelRenderer(livingRenderer.getClass())) {
                  entry = request(texture, livingRenderer.getModel());
               }

               return entry == null ? null : entry.face;
            }
         } else {
            return null;
         }
      } catch (LinkageError | RuntimeException var6) {
         logOnce(var6);
         return null;
      }
   }

   public static void tick(Minecraft minecraft) {
      if (minecraft != null) {
         BlockStateModelSet models = MinimapBlockColors.loadedModels(minecraft);
         if (models != null) {
            if (models != loadedModels) {
               loadedModels = models;
               clear(minecraft);
            }

            int uploads = 0;

            for (Map.Entry<Identifier, MobHeadIcons.Entry> mapping : ENTRIES.entrySet()) {
               MobHeadIcons.Entry entry = mapping.getValue();
               if (entry.pending != null && entry.pending.isDone()) {
                  CompletableFuture<HeadIconComposer.Icon> done = entry.pending;
                  entry.pending = null;

                  try {
                     HeadIconComposer.Icon icon = done.join();
                     if (icon != null) {
                        entry.face = upload(minecraft, icon);
                     }
                  } catch (LinkageError | RuntimeException var8) {
                     logOnce(var8);
                  }

                  if (++uploads >= 6) {
                     break;
                  }
               }
            }
         }
      }
   }

   private static MobHeadIcons.Entry request(Identifier texture, Object model) {
      if (ENTRIES.size() >= 512) {
         clear(Minecraft.getInstance());
      }

      MobHeadIcons.Entry entry = new MobHeadIcons.Entry();
      ENTRIES.put(texture, entry);
      if (model instanceof Model<?> typedModel) {
         List<HeadIconComposer.Quad> quads = HeadGeometry.capture(typedModel);
         if (quads.isEmpty()) {
            return entry;
         } else {
            Optional<Resource> resource = Minecraft.getInstance().getResourceManager().getResource(texture);
            if (resource.isEmpty()) {
               return entry;
            } else {
               Resource found = resource.get();
               entry.pending = CompletableFuture.supplyAsync(() -> compose(found, quads));
               return entry;
            }
         }
      } else {
         return entry;
      }
   }

   private static HeadIconComposer.Icon compose(Resource resource, List<HeadIconComposer.Quad> quads) {
      try {
         HeadIconComposer.Icon var14;
         try (InputStream stream = resource.open()) {
            NativeImage image = NativeImage.read(stream);

            try {
               int width = image.getWidth();
               int height = image.getHeight();
               int[] pixels = new int[width * height];

               for (int y = 0; y < height; y++) {
                  for (int x = 0; x < width; x++) {
                     pixels[y * width + x] = image.getPixel(x, y);
                  }
               }

               var14 = HeadIconComposer.compose(quads, width, height, pixels);
            } catch (Throwable var11) {
               if (image != null) {
                  try {
                     image.close();
                  } catch (Throwable var10) {
                     var11.addSuppressed(var10);
                  }
               }

               throw var11;
            }

            if (image != null) {
               image.close();
            }
         }

         return var14;
      } catch (RuntimeException | IOException var13) {
         return null;
      }
   }

   private static MobHeadIcons.Face upload(Minecraft minecraft, HeadIconComposer.Icon icon) {
      NativeImage image = new NativeImage(icon.width() * 2, icon.height(), true);

      for (int y = 0; y < icon.height(); y++) {
         for (int x = 0; x < icon.width(); x++) {
            int color = icon.argb()[y * icon.width() + x];
            image.setPixel(x, y, color);
            image.setPixel(icon.width() + x, y, color >>> 24 == 0 ? 0 : -1);
         }
      }

      Identifier id = Identifier.fromNamespaceAndPath("voxymapaddon", "mob_icon/" + nextIconId++);
      dev.aell.voxymapaddon.client.compat.DynamicTexture.register(id, new DynamicTexture(() -> "VoxyMap mob icon", image));
      return new MobHeadIcons.Face(id, icon.width(), icon.height());
   }

   private static void clear(Minecraft minecraft) {
      for (Iterator<MobHeadIcons.Entry> iterator = ENTRIES.values().iterator(); iterator.hasNext(); iterator.remove()) {
         MobHeadIcons.Entry entry = iterator.next();
         if (entry.face != null) {
            dev.aell.voxymapaddon.client.compat.DynamicTexture.release(entry.face.icon());
         }
      }
   }

   private static <T extends LivingEntity, S extends LivingEntityRenderState> S createState(LivingEntityRenderer<?, ?, ?> renderer, LivingEntity entity) {
      return (S)((LivingEntityRenderer)renderer).createRenderState(entity, 1.0F);
   }

   private static <S extends LivingEntityRenderState> Identifier textureOf(LivingEntityRenderer<?, ?, ?> renderer, LivingEntityRenderState state) {
      return ((LivingEntityRenderer)renderer).getTextureLocation(state);
   }

   static boolean isSingleModelRenderer(Class<?> rendererClass) {
      return SINGLE_MODEL_RENDERER.computeIfAbsent(rendererClass, MobHeadIcons::declaresNoExtraModels);
   }

   private static boolean declaresNoExtraModels(Class<?> rendererClass) {
      for (Class<?> type = rendererClass; type != null && type != LivingEntityRenderer.class; type = type.getSuperclass()) {
         for (Field field : type.getDeclaredFields()) {
            if (!Modifier.isStatic(field.getModifiers())) {
               Class<?> fieldType = field.getType();
               if (Model.class.isAssignableFrom(fieldType)
                  || AdultAndBabyModelPair.class.isAssignableFrom(fieldType)
                  || Map.class.isAssignableFrom(fieldType)
                  || Collection.class.isAssignableFrom(fieldType)
                  || fieldType.isArray()) {
                  return false;
               }
            }
         }
      }

      return true;
   }

   private static void logOnce(Throwable exception) {
      if (!failureLogged) {
         failureLogged = true;
         VoxyMapClient.LOGGER.warn("[VoxyMap] Could not resolve a minimap head icon; affected mobs keep a dot.", exception);
      }
   }

   private static final class Entry {
      CompletableFuture<HeadIconComposer.Icon> pending;
      MobHeadIcons.Face face;
   }

   public record Face(Identifier icon, int width, int height) {
   }
}
