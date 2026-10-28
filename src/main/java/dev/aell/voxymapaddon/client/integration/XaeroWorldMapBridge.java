package dev.aell.voxymapaddon.client.integration;

import dev.aell.voxymapaddon.client.VoxyMapClient;
import dev.aell.voxymapaddon.client.compat.MinecraftCompat;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

public final class XaeroWorldMapBridge {
   private static final String XAERO_MOD_ID = "xaeroworldmap";
   private static final XaeroWorldMapBridge.Accessor ACCESSOR = resolveAccessor();

   private XaeroWorldMapBridge() {
   }

   public static boolean isAvailable() {
      return ACCESSOR != null;
   }

   public static boolean openWorldMap(Minecraft client) {
      if (isAvailable() && client != null && client.player != null) {
         try {
            Object session = ACCESSOR.getCurrentSession.invoke(null);
            if (session == null) {
               VoxyMapClient.LOGGER.warn("[VoxyMap] Xaero World Map session is not ready yet.");
               return false;
            } else {
               Object mapProcessor = ACCESSOR.getMapProcessor.invoke(session);
               if (mapProcessor == null) {
                  VoxyMapClient.LOGGER.warn("[VoxyMap] Xaero World Map session has no active map processor.");
                  return false;
               } else {
                  Constructor<?> constructor = findGuiMapConstructor(ACCESSOR.constructors, mapProcessor.getClass(), client.player.getClass());
                  if (constructor == null) {
                     VoxyMapClient.LOGGER.warn("[VoxyMap] Xaero World Map GUI constructor is incompatible.");
                     return false;
                  } else {
                     Object screen = constructor.newInstance(null, null, mapProcessor, client.player);
                     MinecraftCompat.showScreen(client, (Screen)screen);
                     return true;
                  }
               }
            }
         } catch (LinkageError | RuntimeException | ReflectiveOperationException var5) {
            VoxyMapClient.LOGGER.warn("[VoxyMap] Could not open Xaero World Map from VoxyMap: {}", var5.toString());
            return false;
         }
      } else {
         return false;
      }
   }

   private static XaeroWorldMapBridge.Accessor resolveAccessor() {
      if (!FabricLoader.getInstance().isModLoaded("xaeroworldmap")) {
         return null;
      } else {
         try {
            Class<?> sessionClass = Class.forName("xaero.map.WorldMapSession");
            Method getCurrentSession = sessionClass.getMethod("getCurrentSession");
            Method getMapProcessor = sessionClass.getMethod("getMapProcessor");
            Constructor<?>[] constructors = Class.forName("xaero.map.gui.GuiMap").getConstructors();
            return new XaeroWorldMapBridge.Accessor(getCurrentSession, getMapProcessor, constructors);
         } catch (LinkageError | RuntimeException | ReflectiveOperationException var4) {
            VoxyMapClient.LOGGER.warn("[VoxyMap] Xaero World Map is installed but its API is incompatible: {}", var4.toString());
            return null;
         }
      }
   }

   private static Constructor<?> findGuiMapConstructor(Constructor<?>[] constructors, Class<?> processorClass, Class<?> playerClass) {
      for (Constructor<?> constructor : constructors) {
         Class<?>[] parameters = constructor.getParameterTypes();
         if (parameters.length == 4
            && Screen.class.isAssignableFrom(parameters[0])
            && Screen.class.isAssignableFrom(parameters[1])
            && parameters[2].isAssignableFrom(processorClass)
            && parameters[3].isAssignableFrom(playerClass)) {
            return constructor;
         }
      }

      return null;
   }

   private record Accessor(Method getCurrentSession, Method getMapProcessor, Constructor<?>[] constructors) {
   }
}
