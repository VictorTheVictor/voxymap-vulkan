package dev.aell.voxymapaddon.client.mixin;

import dev.aell.voxymapaddon.client.VoxyMapClient;
import dev.aell.voxymapaddon.client.map.GraphicsBackend;
import dev.aell.voxymapaddon.client.map.NetherRoofController;
import dev.aell.voxymapaddon.client.map.NetherRoofState;
import dev.aell.voxymapaddon.client.map.OreMaskTexture;
import dev.aell.voxymapaddon.client.map.VoxyShaderPatcher;
import java.util.HashMap;
import java.util.Map;
import me.cortex.voxy.client.core.gl.shader.Shader;
import me.cortex.voxy.client.core.rendering.section.backend.mdic.MDICSectionRenderer;
import me.cortex.voxy.client.core.rendering.section.backend.mdic.MDICViewport;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL13C;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL41C;
import org.lwjgl.opengl.GL45C;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.aell.voxymapaddon.client.map.FocusCompositor;

@Mixin(
   value = {MDICSectionRenderer.class},
   remap = false
)
public abstract class MDICSectionRendererMixin {
   @Shadow
   @Final
   private Shader terrainShader;
   @Shadow
   @Final
   private Shader translucentTerrainShader;
   @Shadow
   @Final
   private me.cortex.voxy.client.core.AbstractRenderPipeline pipeline;
   private int voxymapaddon$opaquePreviousOreTexture = -1;
   private int voxymapaddon$translucentPreviousOreTexture = -1;
   private static final Map<Integer, MDICSectionRendererMixin.VoxymapUniformLocations> voxymapaddon$uniformCache = new HashMap<>();

   private static MDICSectionRendererMixin.VoxymapUniformLocations voxymapaddon$locationsFor(int programId) {
      return voxymapaddon$uniformCache.computeIfAbsent(
         programId,
         id -> {
            MDICSectionRendererMixin.VoxymapUniformLocations locations = new MDICSectionRendererMixin.VoxymapUniformLocations(
               dev.aell.voxymapaddon.client.compat.Gx.glGetUniformLocation(id, "voxymapCutawayEnabled"),
               dev.aell.voxymapaddon.client.compat.Gx.glGetUniformLocation(id, "voxymapGlobalCutawayY"),
               dev.aell.voxymapaddon.client.compat.Gx.glGetUniformLocation(id, "voxymapApertureCenterX"),
               dev.aell.voxymapaddon.client.compat.Gx.glGetUniformLocation(id, "voxymapApertureCenterZ"),
               dev.aell.voxymapaddon.client.compat.Gx.glGetUniformLocation(id, "voxymapApertureInnerY"),
               dev.aell.voxymapaddon.client.compat.Gx.glGetUniformLocation(id, "voxymapApertureRadius"),
               dev.aell.voxymapaddon.client.compat.Gx.glGetUniformLocation(id, "voxymapOreMaskEnabled"),
               dev.aell.voxymapaddon.client.compat.Gx.glGetUniformLocation(id, "voxymapLayerY"),
               dev.aell.voxymapaddon.client.compat.Gx.glGetUniformLocation(id, "voxymapLayerOn"),
               dev.aell.voxymapaddon.client.compat.Gx.glGetUniformLocation(id, "voxymapFocusMode"),
               dev.aell.voxymapaddon.client.compat.Gx.glGetUniformLocation(id, "voxymapFocusPlayer"),
               dev.aell.voxymapaddon.client.compat.Gx.glGetUniformLocation(id, "voxymapFocusCamera"),
               dev.aell.voxymapaddon.client.compat.Gx.glGetUniformLocation(id, "voxymapFocusRadius"),
               dev.aell.voxymapaddon.client.compat.Gx.glGetUniformLocation(id, "voxymapFocusCenter"),
               dev.aell.voxymapaddon.client.compat.Gx.glGetUniformLocation(id, "voxymapFocusForward"),
               dev.aell.voxymapaddon.client.compat.Gx.glGetUniformLocation(id, "voxymapFocusDepth"),
               dev.aell.voxymapaddon.client.compat.Gx.glGetUniformLocation(id, "voxymapFocusWell"),
               dev.aell.voxymapaddon.client.compat.Gx.glGetUniformLocation(id, "voxymapFocusCut"),
               dev.aell.voxymapaddon.client.compat.Gx.glGetUniformLocation(id, "voxymapLampPos"),
               dev.aell.voxymapaddon.client.compat.Gx.glGetUniformLocation(id, "voxymapLampLevel")
            );
            if (locations.enabled() < 0) {
               VoxyMapClient.LOGGER
                  .warn(
                     "[VoxyMap] Roof-removal uniform 'voxymapCutawayEnabled' was not found in the compiled Voxy shader (program {}, expected location {}) - the shader source patch applied, but the driver's linker did not expose the uniform where expected, so the Nether roof removal will not affect rendering on this shader.",
                     id,
                     30
                  );
            }

            return locations;
         }
      );
   }

   /**
    * Voxy нужен только 3D-виду карты: в игре мир рисует Bobby, а Voxy ничего не выводит (его система отрисовки живёт,
    * чтобы 3D-карта открывалась мгновенно; туман и частоту обновления сдерживает {@link dev.aell.voxymapaddon.client.map.VoxyRenderGate}).
    */
   private static boolean voxymapaddon$mapShowsVoxy() {
      return dev.aell.voxymapaddon.client.map.VoxyRenderGate.mapNeedsVoxy();
   }

   @Inject(
      method = {"renderOpaque(Lme/cortex/voxy/client/core/rendering/section/backend/mdic/MDICViewport;)V"},
      at = {@At("HEAD")},
      cancellable = true,
      require = 0
   )
   private void voxymapaddon$setOpaqueRoofCut(MDICViewport viewport, CallbackInfo ci) {
      if (!voxymapaddon$mapShowsVoxy()) {
         ci.cancel();
         return;
      }

      // фокус: круг на экране по матрицам этого кадра (до отрисовки мира). Край собирается только в обычном конвейере Voxy
      // (с шейдерами Iris свой конвейер — там фокуса нет, иначе блоки вырезались бы без края)
      if (VoxyShaderPatcher.isSupported() && GraphicsBackend.rawGl() && this.pipeline instanceof me.cortex.voxy.client.core.NormalRenderPipeline) {
         FocusCompositor.begin(
            viewport.projection, viewport.modelView, viewport.cameraX, viewport.cameraY, viewport.cameraZ, viewport.width, viewport.height,
            viewport.properties.clearDepth(), viewport.properties.isZero2One()
         );
      } else {
         FocusCompositor.cancel();
      }

      voxymapaddon$setRoofCutUniforms(this.terrainShader);
      this.voxymapaddon$opaquePreviousOreTexture = voxymapaddon$setOreMaskUniforms(this.terrainShader);
   }

   /**
    * Фокус: после основного вызова отрисовки (блоки перед целью вырезаны) тот же вызов ещё раз — в слой «спереди», только с
    * этими блоками. Из него {@link FocusCompositor} плавно возвращает их на краю круга.
    */
   @WrapOperation(
      method = "renderTerrain",
      at = {
         @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/ARBIndirectParameters;glMultiDrawElementsIndirectCountARB(IIJJII)V"),
         @At(value = "INVOKE", target = "Lme/cortex/voxy/client/core/gl/vgl/VGL;glMultiDrawElementsIndirectCountARB(IIJJII)V")
      },
      require = 0
   )
   private void voxymapaddon$drawFocusFront(int mode, int type, long indirect, long drawcount, int maxdrawcount, int stride, Operation<Void> original) {
      original.call(mode, type, indirect, drawcount, maxdrawcount, stride);
      if (FocusCompositor.inFrame()) {
         MDICSectionRendererMixin.VoxymapUniformLocations locations = voxymapaddon$locationsFor(this.terrainShader.id());
         if (locations.focusMode() >= 0) {
            dev.aell.voxymapaddon.client.compat.Gx.glProgramUniform1i(this.terrainShader.id(), locations.focusMode(), FocusCompositor.MODE_OCCLUDERS);
            FocusCompositor.drawFront(() -> original.call(mode, type, indirect, drawcount, maxdrawcount, stride));
            dev.aell.voxymapaddon.client.compat.Gx.glProgramUniform1i(this.terrainShader.id(), locations.focusMode(), FocusCompositor.MODE_HOLE);
         }
      }
   }

   @Inject(
      method = {"renderOpaque(Lme/cortex/voxy/client/core/rendering/section/backend/mdic/MDICViewport;)V"},
      at = {@At("RETURN")},
      require = 0
   )
   private void voxymapaddon$restoreOpaqueTexture(MDICViewport viewport, CallbackInfo ci) {
      voxymapaddon$restoreTexture(this.voxymapaddon$opaquePreviousOreTexture, 30);
      this.voxymapaddon$opaquePreviousOreTexture = -1;
   }

   @Inject(
      method = {"renderTranslucent(Lme/cortex/voxy/client/core/rendering/section/backend/mdic/MDICViewport;)V"},
      at = {@At("HEAD")},
      cancellable = true,
      require = 0
   )
   private void voxymapaddon$setTranslucentRoofCut(MDICViewport viewport, CallbackInfo ci) {
      if (!voxymapaddon$mapShowsVoxy()) {
         ci.cancel();
         return;
      }

      voxymapaddon$setRoofCutUniforms(this.translucentTerrainShader);
      this.voxymapaddon$translucentPreviousOreTexture = voxymapaddon$setOreMaskUniforms(this.translucentTerrainShader);
   }

   @Inject(
      method = {"renderTranslucent(Lme/cortex/voxy/client/core/rendering/section/backend/mdic/MDICViewport;)V"},
      at = {@At("RETURN")},
      require = 0
   )
   private void voxymapaddon$restoreTranslucentTexture(MDICViewport viewport, CallbackInfo ci) {
      voxymapaddon$restoreTexture(this.voxymapaddon$translucentPreviousOreTexture, 30);
      this.voxymapaddon$translucentPreviousOreTexture = -1;
   }

   @Inject(
      method = {"renderTemporal(Lme/cortex/voxy/client/core/rendering/section/backend/mdic/MDICViewport;)V"},
      at = {@At("HEAD")},
      cancellable = true,
      require = 0
   )
   private void voxymapaddon$hideTemporalOutsideMap(MDICViewport viewport, CallbackInfo ci) {
      if (!voxymapaddon$mapShowsVoxy()) {
         ci.cancel();
      }
   }

   private static void voxymapaddon$setRoofCutUniforms(Shader shader) {
      if (VoxyShaderPatcher.isSupported() && GraphicsBackend.rawGl()) {
         MDICSectionRendererMixin.VoxymapUniformLocations locations = voxymapaddon$locationsFor(shader.id());
         boolean enabled = NetherRoofController.isActive();
         // срез слоёв 3D-карты: всё выше плоскости отбрасывается попиксельно
         boolean layers = dev.aell.voxymapaddon.client.map.MapLayers.active();
         if (locations.layerOn() >= 0) {
            dev.aell.voxymapaddon.client.compat.Gx.glProgramUniform1i(shader.id(), locations.layerOn(), layers ? 1 : 0);
         }

         if (layers && locations.layerY() >= 0) {
            dev.aell.voxymapaddon.client.compat.Gx.glProgramUniform1f(shader.id(), locations.layerY(), dev.aell.voxymapaddon.client.map.MapLayers.cutY());
         }

         // фокус на игроке: блоки перед целью в круге вырезаются, край — FocusCompositor
         boolean focus = FocusCompositor.inFrame();
         if (locations.focusMode() >= 0) {
            dev.aell.voxymapaddon.client.compat.Gx.glProgramUniform1i(shader.id(), locations.focusMode(), focus ? FocusCompositor.MODE_HOLE : FocusCompositor.MODE_OFF);
         }

         if (focus) {
            FocusCompositor.upload(
               shader.id(), locations.focusCenter(), locations.focusRadius(), locations.focusPlayer(), locations.focusCamera(), locations.focusForward(),
               locations.focusDepth(), locations.focusWell(), locations.focusCut()
            );
         }

         // фонарь у цели фокуса: и в кадре без выреза (цель вне круга, мелкий масштаб) — пока фокус действует
         boolean lamp = dev.aell.voxymapaddon.client.map.PlayerFocus.active();
         if (locations.lampLevel() >= 0) {
            dev.aell.voxymapaddon.client.compat.Gx.glProgramUniform1f(shader.id(), locations.lampLevel(), lamp ? dev.aell.voxymapaddon.client.map.PlayerFocus.LAMP_LEVEL : 0.0F);
         }

         if (lamp && locations.lampPos() >= 0) {
            dev.aell.voxymapaddon.client.compat.Gx.glProgramUniform3f(shader.id(), locations.lampPos(), (float)dev.aell.voxymapaddon.client.map.PlayerFocus.x(),
               (float)dev.aell.voxymapaddon.client.map.PlayerFocus.y() + 1.0F, (float)dev.aell.voxymapaddon.client.map.PlayerFocus.z());
         }

         if (locations.enabled() >= 0) {
            dev.aell.voxymapaddon.client.compat.Gx.glProgramUniform1i(shader.id(), locations.enabled(), enabled ? 1 : 0);
         }

         if (enabled) {
            if (locations.globalCutoff() >= 0) {
               dev.aell.voxymapaddon.client.compat.Gx.glProgramUniform1f(shader.id(), locations.globalCutoff(), NetherRoofState.uniformCutoff());
            }

            if (locations.apertureCenterX() >= 0) {
               dev.aell.voxymapaddon.client.compat.Gx.glProgramUniform1f(shader.id(), locations.apertureCenterX(), NetherRoofState.apertureCenterX());
            }

            if (locations.apertureCenterZ() >= 0) {
               dev.aell.voxymapaddon.client.compat.Gx.glProgramUniform1f(shader.id(), locations.apertureCenterZ(), NetherRoofState.apertureCenterZ());
            }

            if (locations.apertureInnerCutoff() >= 0) {
               dev.aell.voxymapaddon.client.compat.Gx.glProgramUniform1f(shader.id(), locations.apertureInnerCutoff(), NetherRoofState.apertureInnerCutoff());
            }

            if (locations.apertureRadius() >= 0) {
               dev.aell.voxymapaddon.client.compat.Gx.glProgramUniform1f(shader.id(), locations.apertureRadius(), NetherRoofState.apertureRadius());
            }
         }
      }
   }

   private static int voxymapaddon$setOreMaskUniforms(Shader shader) {
      if (VoxyShaderPatcher.isSupported() && GraphicsBackend.rawGl()) {
         MDICSectionRendererMixin.VoxymapUniformLocations locations = voxymapaddon$locationsFor(shader.id());
         boolean enabled = OreMaskTexture.hasAnyMarked();
         if (locations.oreMaskEnabled() >= 0) {
            dev.aell.voxymapaddon.client.compat.Gx.glProgramUniform1i(shader.id(), locations.oreMaskEnabled(), enabled ? 1 : 0);
         }

         if (enabled) {
            int previousActiveTexture = dev.aell.voxymapaddon.client.compat.Gx.glGetInteger(34016);
            dev.aell.voxymapaddon.client.compat.Gx.glActiveTexture(34014);
            int previousTexture = dev.aell.voxymapaddon.client.compat.Gx.glGetInteger(32873);
            dev.aell.voxymapaddon.client.compat.Gx.glActiveTexture(previousActiveTexture);
            dev.aell.voxymapaddon.client.compat.Gx.glBindTextureUnit(30, OreMaskTexture.textureId());
            return previousTexture;
         } else {
            return -1;
         }
      } else {
         return -1;
      }
   }

   private static void voxymapaddon$restoreTexture(int previousTexture, int textureUnit) {
      if (previousTexture >= 0) {
         dev.aell.voxymapaddon.client.compat.Gx.glBindTextureUnit(textureUnit, previousTexture);
      }
   }

   private record VoxymapUniformLocations(
      int enabled, int globalCutoff, int apertureCenterX, int apertureCenterZ, int apertureInnerCutoff, int apertureRadius, int oreMaskEnabled,
      int layerY, int layerOn, int focusMode, int focusPlayer, int focusCamera, int focusRadius, int focusCenter, int focusForward, int focusDepth, int focusWell, int focusCut, int lampPos, int lampLevel
   ) {
   }
}
