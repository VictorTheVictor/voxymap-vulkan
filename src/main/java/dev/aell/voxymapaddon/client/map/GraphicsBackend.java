package dev.aell.voxymapaddon.client.map;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.device.GpuDevice;
import dev.aell.voxymapaddon.client.VoxyMapClient;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import org.lwjgl.opengl.GL;

public final class GraphicsBackend {
   private static volatile GraphicsBackend.Kind detected;

   private GraphicsBackend() {
   }

   public static boolean openGl() {
      GraphicsBackend.Kind kind = detected;
      if (kind == null) {
         kind = detect();
         if (kind == null) {
            return false;
         }
      }

      return kind == GraphicsBackend.Kind.OPENGL;
   }

   /**
    * The addon's raw GL work (ore mask, roof cut, focus edge, window map) can run: real OpenGL, or Vulkan with the
    * voxy-vulkan fork, whose GL emulation runs it.
    */
   public static boolean rawGl() {
      return openGl() || (dev.aell.voxymapaddon.client.compat.Gx.VGL && vulkan());
   }

   private static boolean vulkan() {
      GraphicsBackend.Kind kind = detected;
      if (kind == null) {
         kind = detect();
      }

      return kind == GraphicsBackend.Kind.VULKAN;
   }

   static GraphicsBackend.Kind classify(String backendName, BooleanSupplier glContextCurrent) {
      String name = backendName == null ? "" : backendName.toLowerCase(Locale.ROOT);
      if (name.contains("opengl")) {
         return GraphicsBackend.Kind.OPENGL;
      } else if (name.contains("vulkan")) {
         return GraphicsBackend.Kind.VULKAN;
      } else {
         return glContextCurrent.getAsBoolean() ? GraphicsBackend.Kind.OPENGL : GraphicsBackend.Kind.OTHER;
      }
   }

   private static synchronized GraphicsBackend.Kind detect() {
      if (detected != null) {
         return detected;
      } else {
         String name;
         try {
            GpuDevice device = RenderSystem.tryGetDevice();
            if (device == null) {
               return null;
            }

            name = device.getDeviceInfo().backendName();
         } catch (LinkageError | RuntimeException var2) {
            name = null;
         }

         GraphicsBackend.Kind kind = classify(name, GraphicsBackend::glContextCurrent);
         detected = kind;
         if (kind == GraphicsBackend.Kind.VULKAN && dev.aell.voxymapaddon.client.compat.Gx.VGL) {
            VoxyMapClient.LOGGER.info("[VoxyMap] Graphics backend is Vulkan: the ore mask, roof cut, focus edge and 3D window map run on Voxy's Vulkan GL emulation.");
         } else if (kind != GraphicsBackend.Kind.OPENGL) {
            VoxyMapClient.LOGGER
               .info(
                  "[VoxyMap] Graphics backend is {}, not OpenGL: the ore mask, the Nether roof cut in Voxy shaders and the 3D window map are off.",
                  name == null ? kind : name
               );
         }

         return kind;
      }
   }

   private static boolean glContextCurrent() {
      if (!RenderSystem.isOnRenderThread()) {
         return false;
      } else {
         try {
            GL.getCapabilities();
            return true;
         } catch (LinkageError | IllegalStateException var1) {
            return false;
         }
      }
   }

   public static enum Kind {
      OPENGL,
      VULKAN,
      OTHER;
   }
}
