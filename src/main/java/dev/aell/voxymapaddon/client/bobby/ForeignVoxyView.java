package dev.aell.voxymapaddon.client.bobby;

import dev.aell.voxymapaddon.client.VoxyMapClient;
import java.lang.reflect.Field;
import me.cortex.voxy.client.core.IVoxyRenderSystemHolder;
import me.cortex.voxy.common.world.WorldEngine;
import me.cortex.voxy.commonImpl.WorldIdentifier;
import net.minecraft.client.Minecraft;

/**
 * 3D-вид карты для другого измерения (Незер из обычного мира, второй мир сервера). Voxy рисует один мир — тот, что
 * записан в его держателе отрисовки; на время показа туда подставляется мир выбранного измерения, и Voxy заново создаёт
 * систему отрисовки со своим хранилищем этого мира (папка хранилища считается по «сиду + ключу измерения»). Кэш Bobby
 * этого измерения доливается в хранилище заранее, в фоне ({@link ForeignImports}); показанное измерение — первым.
 * При возврате в своё измерение или закрытии карты всё возвращается как было. Вызывается только когда Voxy стоит.
 */
public final class ForeignVoxyView {
   private static WorldKey shown;
   private static Object shownLevel;
   /** Хранилище показанного мира (пока показан). */
   private static volatile WorldEngine shownEngine;
   private static Field identifierField;
   private static WorldKey failedKey;
   private static long failedAt;

   private ForeignVoxyView() {
   }

   /** Какое измерение сейчас подставлено в Voxy (null — своё). */
   public static WorldKey shown() {
      return shown;
   }

   /** Показать в 3D мир key (своё измерение — вернуть своё); кэш доливается от точки (x, z), куда смотрит карта. */
   public static void show(WorldKey key, double x, double z) {
      Minecraft mc = Minecraft.getInstance();
      if (mc.level == null) {
         return;
      }

      if (key == null || key.equals(WorldKey.of(mc, mc.level))) {
         restore();
         return;
      }

      if (key.equals(shown)) {
         return;
      }

      if (recentlyFailed(key)) {
         return;
      }

      WorldIdentifier target = ForeignImports.identifier(key);
      if (!swap(target)) {
         failedKey = key;
         failedAt = System.nanoTime();
      } else {
         shown = key;
         shownLevel = mc.level;
         shownEngine = target.getOrCreateEngine();
         ForeignImports.prioritize(key, x, z);
         BobbyToVoxy.foreignExtent = ForeignImports.extent(mc, key);
         VoxyMapClient.LOGGER.info("[VoxyMap] 3D map shows {} (seed {})", key.dimension(), key.seedHash());
      }
   }

   /** Вернуть Voxy к измерению игрока. */
   public static void restore() {
      if (shown == null) {
         return;
      }

      Minecraft mc = Minecraft.getInstance();
      WorldIdentifier own = mc.level == null ? null : WorldIdentifier.of(mc.level);
      swap(own);
      shown = null;
      shownEngine = null;
      BobbyToVoxy.foreignExtent = 0;
      ForeignImports.prioritize(null, 0.0, 0.0);
   }

   /**
    * Куда писать изменённые секции, которые Voxy отдаёт миру своей системы отрисовки: пока показан чужой мир, это его
    * хранилище — тогда пишем в мир игрока (null — его хранилища нет). Иначе — то же хранилище.
    */
   public static WorldEngine ownEngineInsteadOf(WorldEngine engine) {
      WorldEngine foreign = shownEngine;
      if (foreign == null || engine != foreign) {
         return engine;
      }

      // хранилище мира игрока создаётся при надобности: его система отрисовки сейчас выключена, и Voxy закрывает
      // хранилище без дела через ~10 с — без создания изменения пропадали бы
      Minecraft mc = Minecraft.getInstance();
      redirected.incrementAndGet();
      return mc.level == null ? null : WorldIdentifier.ofEngine(mc.level);
   }

   private static final java.util.concurrent.atomic.AtomicLong redirected = new java.util.concurrent.atomic.AtomicLong();

   /** Сколько секунд мира игрока уведено из чужого хранилища в своё (для самотеста). */
   public static long redirected() {
      return redirected.get();
   }

   /** Показ key не удался недавно (Voxy не смог переключиться) — не пробовать каждый кадр. */
   public static boolean recentlyFailed(WorldKey key) {
      return key != null && key.equals(failedKey) && System.nanoTime() - failedAt < 10_000_000_000L;
   }

   /** Подставить мир в держатель отрисовки Voxy и пересоздать систему отрисовки. */
   private static boolean swap(WorldIdentifier target) {
      IVoxyRenderSystemHolder holder = IVoxyRenderSystemHolder.getNullableHolder();
      if (holder == null) {
         return false;
      }

      try {
         Field field = identifierField(holder);
         if (field == null) {
            VoxyMapClient.LOGGER.warn("[VoxyMap] Voxy world field not found; 3D view of another dimension is off");
            return false;
         }

         Object previous = field.get(holder);
         holder.voxy$shutdownRenderer();
         field.set(holder, target);
         try {
            holder.voxy$createRenderer();
            return true;
         } catch (RuntimeException | LinkageError e) {
            // не поднялась система отрисовки для показанного мира — вернуть прежний мир, иначе Voxy остался бы пустым
            VoxyMapClient.LOGGER.warn("[VoxyMap] Could not switch Voxy to another dimension", e);
            holder.voxy$shutdownRenderer();
            field.set(holder, previous);
            holder.voxy$createRenderer();
            return false;
         }
      } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
         VoxyMapClient.LOGGER.warn("[VoxyMap] Could not switch Voxy back", e);
         return false;
      }
   }

   /** Поле с миром в держателе Voxy (добавлено его миксином в отрисовщик уровня) — ищется по типу. */
   private static Field identifierField(Object holder) {
      if (identifierField != null) {
         return identifierField;
      }

      for (Class<?> c = holder.getClass(); c != null; c = c.getSuperclass()) {
         for (Field f : c.getDeclaredFields()) {
            if (f.getType() == WorldIdentifier.class && !java.lang.reflect.Modifier.isStatic(f.getModifiers())) {
               f.setAccessible(true);
               identifierField = f;
               return f;
            }
         }
      }

      return null;
   }

   /** Каждый тик клиента: страховка возврата и фоновый долив других измерений. */
   public static void tick(Minecraft mc) {
      if (shown != null && mc.level != shownLevel) {
         // сменился мир: Voxy сам подставил новый, наш показ больше не действует
         shown = null;
         shownEngine = null;
         BobbyToVoxy.foreignExtent = 0;
         ForeignImports.prioritize(null, 0.0, 0.0);
      }

      if (shown != null && !(dev.aell.voxymapaddon.client.compat.MinecraftCompat.currentScreen(mc) instanceof dev.aell.voxymapaddon.client.gui.MapScreen)) {
         // карта закрылась любым путём — вернуть Voxy к миру игрока
         restore();
      }

      ForeignImports.tick(mc);
   }
}
