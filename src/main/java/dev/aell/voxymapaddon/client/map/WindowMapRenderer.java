package dev.aell.voxymapaddon.client.map;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.aell.voxymapaddon.client.VoxyMapClient;
import java.lang.reflect.Method;
import me.cortex.voxy.client.core.IVoxyRenderSystemHolder;
import me.cortex.voxy.client.core.RenderProperties;
import me.cortex.voxy.client.core.VoxyRenderSystem;
import me.cortex.voxy.client.core.rendering.Viewport;
import net.caffeinemc.mods.sodium.client.util.FogParameters;
import net.fabricmc.loader.api.FabricLoader;
import net.irisshaders.iris.api.v0.IrisApi;
import net.minecraft.client.renderer.Projection;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector4f;

public final class WindowMapRenderer {
   public static final Object VIEWPORT_KEY = new Object();
   private static final int MAX_TARGET_SIZE = 2048;
   private static final float NEAR_PLANE = 0.5F;
   private static final float FAR_PLANE = 16384.0F;
   private static final Vector4f CLEAR_COLOR = new Vector4f(0.043F, 0.071F, 0.125F, 1.0F);
   private static final float NO_FOG_DISTANCE = 1.0E7F;
   private static final FogParameters NO_FOG = new FogParameters(CLEAR_COLOR.x, CLEAR_COLOR.y, CLEAR_COLOR.z, 0.0F, 1.0E7F, 1.0E7F, 1.0E7F, 1.0E7F);
   private static final Method GET_OR_CREATE = resolveGetOrCreate();
   private static boolean rendering;
   private static boolean failed;
   /** Отдельный кадр со своим вьюпортом Voxy: окно карты и миникарта не делят цель и матрицы. */
   public static final class Slot {
      final Object viewportKey;
      final String label;
      RenderTarget target;
      final Matrix4f viewProjection = new Matrix4f();
      double cameraX;
      double cameraY;
      double cameraZ;
      boolean hasFrame;

      Slot(Object viewportKey, String label) {
         this.viewportKey = viewportKey;
         this.label = label;
      }
   }

   public static final Slot WINDOW = new Slot(VIEWPORT_KEY, "VoxyMap window map");
   public static final Slot MINIMAP = new Slot(new Object(), "VoxyMap minimap");
   private static Object activeKey = VIEWPORT_KEY;

   private WindowMapRenderer() {
   }

   public static boolean rendering() {
      return WindowMapState.rendering;
   }

   public static Object windowViewport(Object selector) {
      if (GET_OR_CREATE == null) {
         return null;
      } else {
         try {
            return GET_OR_CREATE.invoke(selector, activeKey);
         } catch (RuntimeException | LinkageError | ReflectiveOperationException var2) {
            fail(var2);
            return null;
         }
      }
   }

   public static WindowMapRenderer.Status status() {
      if (failed || GET_OR_CREATE == null || !GraphicsBackend.rawGl()) {
         return WindowMapRenderer.Status.FAILED;
      } else if (shaderPackInUse()) {
         return WindowMapRenderer.Status.SHADER_PACK;
      } else {
         try {
            return IVoxyRenderSystemHolder.getNullable() == null ? WindowMapRenderer.Status.NO_VOXY : WindowMapRenderer.Status.READY;
         } catch (LinkageError | RuntimeException var1) {
            fail(var1);
            return WindowMapRenderer.Status.FAILED;
         }
      }
   }

   public static boolean render(VoxyMapCameraController.Pose pose, int width, int height) {
      return render(WINDOW, pose, width, height);
   }

   public static boolean render(Slot slot, VoxyMapCameraController.Pose pose, int width, int height) {
      slot.hasFrame = false;
      if (status() == WindowMapRenderer.Status.READY && width > 0 && height > 0) {
         int targetWidth = Math.min(width, 2048);
         int targetHeight = Math.min(height, 2048);

         boolean var11;
         try {
            VoxyRenderSystem system = IVoxyRenderSystemHolder.getNullable();
            if (slot.target == null) {
               slot.target = new TextureTarget(slot.label, targetWidth, targetHeight, GpuFormat.RGBA8_UNORM, GpuFormat.D32_FLOAT);
            } else if (slot.target.width != targetWidth || slot.target.height != targetHeight) {
               slot.target.resize(targetWidth, targetHeight);
            }
            RenderTarget target = slot.target;

            RenderSystem.getDevice()
               .createCommandEncoder()
               .clearColorAndDepthTextures(target.getColorTexture(), CLEAR_COLOR, target.getDepthTexture(), RenderProperties.getRenderProperties().clearDepth());
            Projection projection = new Projection();
            projection.setupPerspective(0.5F, 16384.0F, pose.fov(), targetWidth, targetHeight);
            Matrix4f projectionMatrix = projection.getMatrix(new Matrix4f());
            Quaternionf rotation = new Quaternionf()
               .rotationYXZ((float) Math.PI - (float)Math.toRadians(pose.yaw()), -((float)Math.toRadians(pose.pitch())), 0.0F);
            Matrix4f modelView = new Matrix4f().rotation(rotation.conjugate(new Quaternionf()));
            rendering = true;
            activeKey = slot.viewportKey;
            WindowMapState.rendering = true;
            Viewport<?> viewport = system.setupViewport(projectionMatrix, modelView, NO_FOG, targetWidth, targetHeight, pose.x(), pose.y(), pose.z());
            if (viewport != null) {
               try {
                  system.renderOpaque(
                     viewport,
                     dev.aell.voxymapaddon.client.compat.Gx.textureName(target.getDepthTextureView()),
                     dev.aell.voxymapaddon.client.compat.Gx.textureName(target.getColorTextureView())
                  );
               } finally {
                  dev.aell.voxymapaddon.client.compat.Gx.endVulkanWork();
               }
               slot.viewProjection.set(projectionMatrix).mul(modelView);
               slot.cameraX = pose.x();
               slot.cameraY = pose.y();
               slot.cameraZ = pose.z();
               slot.hasFrame = true;
               return true;
            }

            var11 = false;
         } catch (LinkageError | RuntimeException var15) {
            fail(var15);
            return false;
         } finally {
            rendering = false;
            activeKey = VIEWPORT_KEY;
            WindowMapState.rendering = false;
         }

         return var11;
      } else {
         return false;
      }
   }

   public static GpuTextureView colorView() {
      return colorView(WINDOW);
   }

   public static GpuTextureView colorView(Slot slot) {
      return slot.hasFrame && slot.target != null ? slot.target.getColorTextureView() : null;
   }

   public static GpuSampler sampler() {
      return RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
   }

   public static double[] project(double worldX, double worldY, double worldZ) {
      return project(WINDOW, worldX, worldY, worldZ);
   }

   public static double[] project(Slot slot, double worldX, double worldY, double worldZ) {
      if (!slot.hasFrame) {
         return null;
      } else {
         Vector4f clip = slot.viewProjection
            .transform(new Vector4f((float)(worldX - slot.cameraX), (float)(worldY - slot.cameraY), (float)(worldZ - slot.cameraZ), 1.0F));
         if (clip.w <= 0.05F) {
            return null;
         } else {
            double ndcX = clip.x / clip.w;
            double ndcY = clip.y / clip.w;
            return Double.isFinite(ndcX) && Double.isFinite(ndcY)
               ? new double[]{Math.clamp(ndcX, -1000000.0, 1000000.0), Math.clamp(ndcY, -1000000.0, 1000000.0)}
               : null;
         }
      }
   }

   public static void release() {
      release(WINDOW);
   }

   public static void release(Slot slot) {
      slot.hasFrame = false;
      if (slot.target != null) {
         slot.target.destroyBuffers();
         slot.target = null;
      }
   }

   private static boolean shaderPackInUse() {
      if (!FabricLoader.getInstance().isModLoaded("iris")) {
         return false;
      } else {
         try {
            return IrisApi.getInstance().isShaderPackInUse();
         } catch (LinkageError | RuntimeException var1) {
            return true;
         }
      }
   }

   private static void fail(Throwable exception) {
      if (!failed) {
         failed = true;
         VoxyMapClient.LOGGER.warn("[VoxyMap] 3D map in the Spatial GUI window is off: Voxy could not render a second view.", exception);
      }
   }

   private static Method resolveGetOrCreate() {
      try {
         Method method = Class.forName("me.cortex.voxy.client.core.rendering.ViewportSelector").getDeclaredMethod("getOrCreate", Object.class);
         method.setAccessible(true);
         return method;
      } catch (RuntimeException | LinkageError | ReflectiveOperationException var1) {
         VoxyMapClient.LOGGER.warn("[VoxyMap] Voxy has no extra viewports; the window map stays flat.", var1);
         return null;
      }
   }

   public static enum Status {
      READY,
      NO_VOXY,
      SHADER_PACK,
      FAILED;
   }
}
