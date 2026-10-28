package dev.aell.voxymapaddon.client.bobby;

import dev.aell.voxymapaddon.client.map.VoxySectionBridge;
import java.io.File;
import java.lang.reflect.Field;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import me.cortex.voxy.common.world.WorldEngine;
import me.cortex.voxy.commonImpl.ImportManager;
import me.cortex.voxy.commonImpl.VoxyCommon;
import me.cortex.voxy.commonImpl.VoxyInstance;
import me.cortex.voxy.commonImpl.importers.WorldImporter;
import net.minecraft.world.level.Level;

/**
 * Запуск импорта кэша Bobby в Voxy и признак «хранилище занято».
 *
 * <p>Признак «идёт» у импортёра Voxy после конца работы не сбрасывается, поэтому раньше свободу проверяли пустым
 * импортом — и каждый такой «импорт» писал в чат «Voxy world import finished in 0 seconds». Теперь занятость смотрится в
 * таблице менеджера импорта Voxy: по окончании импорта Voxy сам убирает из неё запись.
 *
 * <p>Свои импорты помечаются: сообщение в чат о конце импорта не пишется, а у фоновых нет и полоски прогресса
 * ({@link dev.aell.voxymapaddon.client.mixin.VoxyImportTaskMixin}).
 */
public final class VoxyImports {
   /** Свои импортёры: true — фоновый (без полоски прогресса). */
   private static final Map<Object, Boolean> OURS = Collections.synchronizedMap(new WeakHashMap<>());
   private static Field active;
   /** Таблицу импорта Voxy не прочитать (другая версия Voxy) — импорт выключен, чтобы не записать в учёт недоделанное. */
   private static volatile boolean unsupported;
   private static final java.util.concurrent.atomic.AtomicInteger CANCELLING = new java.util.concurrent.atomic.AtomicInteger();

   /** Состояние порции: идёт, закончена, или оборвана (Voxy выключили/перезапустили) — тогда в учёт её не писать. */
   public enum Status {
      BUSY,
      DONE,
      LOST
   }

   private VoxyImports() {
   }

   /** Текущий экземпляр Voxy (запоминается при запуске порции: сменился — порция оборвана). */
   public static Object instance() {
      return VoxyCommon.getInstance();
   }

   /** Что с порцией, запущенной в engine при экземпляре Voxy started. */
   public static Status status(WorldEngine engine, Object started) {
      VoxyInstance instance = VoxyCommon.getInstance();
      if (instance == null || instance != started || engine == null || unsupported) {
         return Status.LOST;
      }

      ImportManager manager = instance.getImportManager();
      try {
         if (active == null) {
            Field f = ImportManager.class.getDeclaredField("activeImporters");
            f.setAccessible(true);
            active = f;
         }

         synchronized (manager) {
            return ((Map<?, ?>)active.get(manager)).containsKey(engine) ? Status.BUSY : Status.DONE;
         }
      } catch (ReflectiveOperationException | RuntimeException e) {
         unsupported = true;
         dev.aell.voxymapaddon.client.VoxyMapClient.LOGGER.warn("[VoxyMap] Voxy import table not readable; Bobby import into Voxy is off", e);
         return Status.LOST;
      }
   }

   /** Идёт ли сейчас отмена импорта (в фоне): папку порции пока не трогать. */
   public static boolean cancelling() {
      return CANCELLING.get() > 0;
   }

   /**
    * Отмена импорта в фоне: Voxy при отмене ждёт, пока его поток доделает начатое (до секунд), — на основном потоке игра
    * замирала. after — после отмены (например, удалить папку порции).
    */
   public static void cancelAsync(WorldEngine engine, Runnable after) {
      VoxyInstance instance = VoxyCommon.getInstance();
      CANCELLING.incrementAndGet();
      Thread t = new Thread(() -> {
         try {
            // ссылка на движок: отмена ждёт поток Voxy, мир за это время не должен освободиться
            if (instance != null && engine != null && VoxySectionBridge.holdRef(engine)) {
               try {
                  instance.getImportManager().cancelImport(engine);
               } finally {
                  VoxySectionBridge.dropRef(engine);
               }
            }
         } catch (LinkageError | RuntimeException ignored) {
         } finally {
            try {
               if (after != null) {
                  after.run();
               }
            } finally {
               CANCELLING.decrementAndGet();
            }
         }
      }, "VoxyMap import cancel");
      t.setDaemon(true);
      t.start();
   }

   /** Импорт папки с регионами в хранилище engine; false — хранилище занято или Voxy нет. */
   public static boolean start(WorldEngine engine, Level level, File dir, boolean background) {
      VoxyInstance instance = VoxyCommon.getInstance();
      if (instance == null || engine == null || level == null || unsupported) {
         return false;
      }

      if (!VoxySectionBridge.holdRef(engine)) {
         return false;
      }

      try {
         return instance.getImportManager().makeAndRunIfNone(engine, () -> {
            WorldImporter importer = new WorldImporter(engine, level, instance.getServiceManager(), instance.savingServiceRateLimiter);
            OURS.put(importer, background);
            importer.importRegionDirectoryAsync(dir);
            return importer;
         });
      } finally {
         VoxySectionBridge.dropRef(engine);
      }
   }

   /** Импортёр наш (сообщение в чат не нужно). */
   public static boolean ours(Object importer) {
      return importer != null && OURS.containsKey(importer);
   }

   /** Импортёр наш и фоновый (без полоски прогресса). */
   public static boolean background(Object importer) {
      return importer != null && Boolean.TRUE.equals(OURS.get(importer));
   }
}
