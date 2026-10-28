package dev.aell.voxymapaddon.client.map;

import dev.aell.voxymapaddon.client.VoxyMapClient;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

public final class AtomicPropertiesWriter {
   private static final long DEBOUNCE_MILLIS = 100L;
   private static final ScheduledThreadPoolExecutor WORKER = new ScheduledThreadPoolExecutor(1, runnable -> {
      Thread thread = new Thread(runnable, "VoxyMap-Config-Writer");
      thread.setDaemon(true);
      return thread;
   });
   private static final Object LOCK = new Object();
   private static final Map<Path, AtomicPropertiesWriter.PendingWrite> PENDING = new HashMap<>();

   private AtomicPropertiesWriter() {
   }

   public static void save(Path target, Path backup, Path temporary, Properties properties, String comment) {
      Properties snapshot = new Properties();
      snapshot.putAll(properties);
      synchronized (LOCK) {
         AtomicPropertiesWriter.PendingWrite previous = PENDING.remove(target);
         if (previous != null && previous.future != null) {
            previous.future.cancel(false);
         }

         AtomicPropertiesWriter.PendingWrite pending = new AtomicPropertiesWriter.PendingWrite(target, backup, temporary, snapshot, comment);
         pending.future = WORKER.schedule(() -> persistAndRemove(pending), 100L, TimeUnit.MILLISECONDS);
         PENDING.put(target, pending);
      }
   }

   public static void flush() {
      List<AtomicPropertiesWriter.PendingWrite> writes;
      synchronized (LOCK) {
         writes = new ArrayList<>(PENDING.values());
         PENDING.clear();
         writes.forEach(write -> {
            if (write.future != null) {
               write.future.cancel(false);
            }
         });
      }

      try {
         Future<?> barrier = WORKER.submit(() -> writes.forEach(AtomicPropertiesWriter::persist));
         barrier.get(10L, TimeUnit.SECONDS);
      } catch (Exception var3) {
         VoxyMapClient.LOGGER.error("[VoxyMap] Timed out flushing client configuration", var3);
      }
   }

   private static void persistAndRemove(AtomicPropertiesWriter.PendingWrite write) {
      synchronized (LOCK) {
         if (PENDING.get(write.target) != write) {
            return;
         }

         PENDING.remove(write.target);
      }

      persist(write);
   }

   private static void persist(AtomicPropertiesWriter.PendingWrite write) {
      try {
         Files.createDirectories(write.target.getParent());
         FileOutputStream output = new FileOutputStream(write.temporary.toFile());

         try (Writer writer = new OutputStreamWriter(output, StandardCharsets.UTF_8)) {
            write.properties.store(writer, write.comment);
            writer.flush();
            output.getFD().sync();
         } catch (Throwable var9) {
            try {
               output.close();
            } catch (Throwable var6) {
               var9.addSuppressed(var6);
            }

            throw var9;
         }

         output.close();
         if (isReadableProperties(write.target)) {
            Files.copy(write.target, write.backup, StandardCopyOption.REPLACE_EXISTING);
         }

         replaceAtomically(write.temporary, write.target);
      } catch (IOException var10) {
         VoxyMapClient.LOGGER.error("[VoxyMap] Could not save {}", write.target, var10);

         try {
            Files.deleteIfExists(write.temporary);
         } catch (IOException var5) {
            var10.addSuppressed(var5);
         }
      }
   }

   /** Файл из одних нулей и пробелов — так выглядит конфиг после сбоя питания. */
   public static boolean looksTruncated(Path path) {
      try {
         if (!Files.exists(path)) {
            return false;
         } else {
            byte[] bytes = Files.readAllBytes(path);

            for (byte value : bytes) {
               if (value != 0 && !Character.isWhitespace((int)value)) {
                  return false;
               }
            }

            return true;
         }
      } catch (IOException var6) {
         return false;
      }
   }

   private static boolean isReadableProperties(Path path) {
      if (Files.exists(path) && !looksTruncated(path)) {
         try {
            boolean var2;
            try (Reader reader = new InputStreamReader(Files.newInputStream(path), StandardCharsets.UTF_8)) {
               new Properties().load(reader);
               var2 = true;
            }

            return var2;
         } catch (IllegalArgumentException | IOException var6) {
            return false;
         }
      } else {
         return false;
      }
   }

   private static void replaceAtomically(Path source, Path target) throws IOException {
      try {
         Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
      } catch (AtomicMoveNotSupportedException var3) {
         Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
      }
   }

   static {
      WORKER.setRemoveOnCancelPolicy(true);
   }

   private static final class PendingWrite {
      private final Path target;
      private final Path backup;
      private final Path temporary;
      private final Properties properties;
      private final String comment;
      private ScheduledFuture<?> future;

      private PendingWrite(Path target, Path backup, Path temporary, Properties properties, String comment) {
         this.target = target;
         this.backup = backup;
         this.temporary = temporary;
         this.properties = properties;
         this.comment = comment;
      }
   }
}
