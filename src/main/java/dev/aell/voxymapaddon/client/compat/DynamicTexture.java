package dev.aell.voxymapaddon.client.compat;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.resources.Identifier;

/**
 * Замена ванильного DynamicTexture, которого в 26.4 больше нет: картинка в памяти + текстура на GPU.
 * Регистрируется под Identifier через ExternalTextureProvider (как карты в MapTextureManager), поэтому
 * обычный g.blit(..., id, ...) её находит. Поведение — как у DynamicTexture из 26.3: RGBA8, REPEAT + NEAREST.
 *
 * TextureManager.release(id) в 26.4 не закрывает внешние текстуры, поэтому регистрировать и освобождать
 * нужно через {@link #register} и {@link #release}.
 */
public final class DynamicTexture implements AutoCloseable {
   private static final Map<Identifier, DynamicTexture> REGISTERED = new HashMap<>();

   private NativeImage pixels;
   private TextureResources resources;

   public DynamicTexture(Supplier<String> label, NativeImage image) {
      this.pixels = image;
      this.create(label);
      this.upload();
   }

   public DynamicTexture(Supplier<String> label, int width, int height, boolean zero) {
      this.pixels = new NativeImage(width, height, zero);
      this.create(label);
   }

   private void create(Supplier<String> label) {
      GpuDevice device = RenderSystem.getDevice();
      GpuTexture texture = device.createTexture(label, 5, GpuFormat.RGBA8_UNORM, this.pixels.getWidth(), this.pixels.getHeight(), 1, 1);
      GpuSampler sampler = RenderSystem.getSamplerCache().getRepeat(FilterMode.NEAREST);
      GpuTextureView view = device.createTextureView(texture);
      this.resources = new TextureResources(texture, view, sampler);
   }

   public void upload() {
      if (this.resources != null) {
         this.pixels.writeToGpuTexture(RenderSystem.getDevice().createCommandEncoder(), this.resources.texture());
      }
   }

   public NativeImage getPixels() {
      return this.pixels;
   }

   public void setPixels(NativeImage pixels) {
      this.pixels.close();
      this.pixels = pixels;
   }

   public GpuTexture getTexture() {
      return this.resources.texture();
   }

   public GpuTextureView getTextureView() {
      return this.resources.textureView();
   }

   public GpuSampler getSampler() {
      return this.resources.sampler();
   }

   @Override
   public void close() {
      this.pixels.close();
      if (this.resources != null) {
         this.resources.close();
         this.resources = null;
      }
   }

   /** Как TextureManager.register в 26.3: прежняя текстура под этим id закрывается. */
   public static void register(Identifier id, DynamicTexture texture) {
      Minecraft.getInstance().getTextureManager().registerProvider(id, new ExternalTextureProvider(texture.resources));
      DynamicTexture old = REGISTERED.put(id, texture);
      if (old != null && old != texture) {
         old.close();
      }
   }

   /** Как TextureManager.release в 26.3: снимает регистрацию и закрывает текстуру, если она наша. */
   public static void release(Identifier id) {
      Minecraft.getInstance().getTextureManager().release(id);
      DynamicTexture old = REGISTERED.remove(id);
      if (old != null) {
         old.close();
      }
   }
}
