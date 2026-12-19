package dev.aell.voxymapaddon.client.mixin;

import java.util.List;
import java.util.Set;
import net.fabricmc.loader.api.FabricLoader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

public final class VoxyMapMixinPlugin implements IMixinConfigPlugin {
   private static final String IRIS_MIXIN_PREFIX = "dev.aell.voxymapaddon.client.mixin.Iris";
   private static final String SPATIAL_GUI_MIXIN_PREFIX = "dev.aell.voxymapaddon.client.mixin.SpatialGui";

   public void onLoad(String mixinPackage) {
   }

   public String getRefMapperConfig() {
      return null;
   }

   public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
      if (targetClassName.startsWith("com.voxymap.")) {
         // заглушки оригинального VoxyMap LTS — только когда он стоит рядом
         return FabricLoader.getInstance().isModLoaded("voxymap");
      }

      if (targetClassName.startsWith("xaero.")) {
         // переход в Xaero World Map — только когда он стоит
         return FabricLoader.getInstance().isModLoaded("xaeroworldmap");
      }

      if (targetClassName.startsWith("fi.dy.masa.litematica.")) {
         // Litematica — только когда она стоит
         return FabricLoader.getInstance().isModLoaded("litematica");
      }

      if (targetClassName.startsWith("mobius.voxyseedgen.")) {
         // Voxy SeedGen: only when it is installed
         return FabricLoader.getInstance().isModLoaded("voxyseedgen");
      }

      if (targetClassName.startsWith("me.cortex.voxy.")) {
         // Voxy — необязательный мод: без него вставки в его классы не нужны
         return FabricLoader.getInstance().isModLoaded("voxy");
      }

      if (mixinClassName.startsWith("dev.aell.voxymapaddon.client.mixin.Sodium")) {
         return FabricLoader.getInstance().isModLoaded("sodium");
      } else if (mixinClassName.startsWith("dev.aell.voxymapaddon.client.mixin.Iris")) {
         return FabricLoader.getInstance().isModLoaded("iris");
      } else {
         return mixinClassName.startsWith("dev.aell.voxymapaddon.client.mixin.SpatialGui") ? FabricLoader.getInstance().isModLoaded("spatial-gui") : true;
      }
   }

   public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
   }

   public List<String> getMixins() {
      return null;
   }

   public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
   }

   public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
   }
}
