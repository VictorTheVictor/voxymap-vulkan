package dev.aell.voxymapaddon.client.map;

import dev.aell.voxymapaddon.client.VoxyMapClient;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpClient.Version;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse.BodyHandlers;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import me.cortex.voxy.common.world.WorldEngine;
import me.cortex.voxy.commonImpl.WorldIdentifier;
import net.minecraft.client.Minecraft;

public final class MapShareClient {
   private static final int MAGIC = 1447903568;
   private static final byte PROTOCOL_VERSION = 5;
   /** С этой версии после номера идёт ключ измерения отправителя. */
   private static final int FIRST_VERSION_WITH_DIMENSION = 5;
   private static final int FIRST_VERSION_WITH_END_MARKER = 4;
   private static final int END_OF_SECTIONS = Integer.MIN_VALUE;
   private static final byte MIN_SUPPORTED_PROTOCOL_VERSION = 2;
   private static final int CHUNK_SECTION_VOXELS = 4096;
   private static final int PROGRESS_LOG_INTERVAL = 2000;
   private static final String ESTIMATED_BYTES_HEADER = "X-VoxyMap-Estimated-Bytes";
   private static final String SENDER_TOKEN_HEADER = "X-VoxyMap-Sender-Token";
   private static final String RECEIVER_TOKEN_HEADER = "X-VoxyMap-Receiver-Token";
   private static final long SHARE_RETRY_DELAY_MILLIS = 3000L;
   private static final long CONFIRMATION_POLL_TIMEOUT_SECONDS = 130L;
   private static final long CONFIRMATION_POLL_INTERVAL_MILLIS = 400L;
   private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10L);
   private static final Duration CONTROL_REQUEST_TIMEOUT = Duration.ofSeconds(15L);
   private static final Duration TRANSFER_REQUEST_TIMEOUT = Duration.ofMinutes(31L);
   private static final HttpClient HTTP = HttpClient.newBuilder()
      .version(Version.HTTP_1_1)
      .connectTimeout(CONNECT_TIMEOUT)
      .executor(Executors.newFixedThreadPool(4, runnable -> {
         Thread thread = new Thread(runnable, "VoxyMap-MapShare-Http");
         thread.setDaemon(true);
         return thread;
      }))
      .build();
   private static final ExecutorService WORKERS = Executors.newFixedThreadPool(2, runnable -> {
      Thread thread = new Thread(runnable, "VoxyMap-MapShare-Worker");
      thread.setDaemon(true);
      return thread;
   });
   private static volatile boolean sharingActive = false;
   private static volatile MapShareClient.ShareStatus shareStatus = MapShareClient.ShareStatus.IDLE;
   private static volatile int shareCompletedCount = 0;
   private static volatile int shareSectionsSentThisAttempt = 0;
   private static volatile int shareSectionsTotalThisAttempt = 0;
   private static volatile long shareEstimatedBytes = 0L;
   private static volatile String shareCode = null;
   private static volatile String shareError = null;
   private static volatile WorldIdentifier sharingWorldId = null;
   private static volatile MapShareBounds sharingBounds = null;
   private static volatile MapShareClient.ReceiveStatus receiveStatus = MapShareClient.ReceiveStatus.IDLE;
   private static volatile int receiveImportedCount = 0;
   private static volatile int receiveSkippedCount = 0;
   private static volatile int receiveTotalCount = 0;
   private static volatile long receiveEstimatedBytes = 0L;
   private static volatile String receiveError = null;
   private static volatile WorldIdentifier receivingWorldId = null;
   private static volatile String receivingBaseUrl = null;
   private static volatile String receivingCode = null;
   private static volatile String receivingToken = null;
   private static volatile int receiveSession = 0;
   private static volatile Future<?> activeShareTask = null;
   private static volatile Future<?> activeReceiveTask = null;

   private MapShareClient() {
   }

   public static boolean isSharing() {
      return sharingActive;
   }

   public static String shareCode() {
      return shareCode;
   }

   public static MapShareClient.ShareStatus shareStatus() {
      return shareStatus;
   }

   public static int shareCompletedCount() {
      return shareCompletedCount;
   }

   public static int shareSectionsSentThisAttempt() {
      return shareSectionsSentThisAttempt;
   }

   public static int shareSectionsTotalThisAttempt() {
      return shareSectionsTotalThisAttempt;
   }

   public static long shareEstimatedBytes() {
      return shareEstimatedBytes;
   }

   public static String shareError() {
      return shareError;
   }

   /** Обмен картой передаёт секции мира Voxy — без Voxy он недоступен. */
   public static boolean available() {
      return VoxyPresence.voxy();
   }

   public static String startSharing(Minecraft minecraft, String serverAddress) {
      return startSharing(minecraft, serverAddress, null);
   }

   public static synchronized String startSharing(Minecraft minecraft, String serverAddress, MapShareBounds bounds) {
      WorldIdentifier worldId = VoxySectionBridge.currentWorldIdentifier(minecraft);
      if (worldId == null) {
         return null;
      } else {
         if (sharingActive) {
            if (worldId.equals(sharingWorldId)) {
               return shareCode;
            }

            stopSharing();
         }

         String code = generateCode();
         shareCode = code;
         sharingWorldId = worldId;
         sharingBounds = bounds;
         sharingActive = true;
         shareStatus = MapShareClient.ShareStatus.WAITING;
         shareCompletedCount = 0;
         shareSectionsSentThisAttempt = 0;
         shareError = null;
         String baseUrl = normalize(serverAddress);
         activeShareTask = WORKERS.submit(() -> shareLoop(worldId, bounds, baseUrl, code));
         return code;
      }
   }

   public static synchronized void stopSharing() {
      sharingActive = false;
      shareStatus = MapShareClient.ShareStatus.IDLE;
      shareCode = null;
      sharingWorldId = null;
      sharingBounds = null;
      if (activeShareTask != null) {
         activeShareTask.cancel(true);
         activeShareTask = null;
      }
   }

   public static void stopIfWorldChanged(Minecraft minecraft) {
      boolean receiveSessionActive = receiveStatus == MapShareClient.ReceiveStatus.RECEIVING
         || receiveStatus == MapShareClient.ReceiveStatus.AWAITING_CONFIRMATION
         || receiveStatus == MapShareClient.ReceiveStatus.CONNECTING;
      if (sharingActive || receiveSessionActive) {
         WorldIdentifier currentWorldId = VoxySectionBridge.currentWorldIdentifier(minecraft);
         if (sharingActive && !Objects.equals(sharingWorldId, currentWorldId)) {
            stopSharing();
         }

         if (receiveSessionActive && !Objects.equals(receivingWorldId, currentWorldId)) {
            stopReceiving();
            receiveStatus = MapShareClient.ReceiveStatus.ERROR;
            receiveError = "World changed during receive";
         }
      }
   }

   private static boolean isCurrentShare(String code) {
      return sharingActive && code.equals(shareCode);
   }

   private static void shareLoop(WorldIdentifier worldId, MapShareBounds bounds, String baseUrl, String code) {
      while (isCurrentShare(code) && !Thread.currentThread().isInterrupted()) {
         shareStatus = MapShareClient.ShareStatus.WAITING;

         try {
            if (!sendOnce(worldId, bounds, baseUrl, code) && isCurrentShare(code)) {
               sleepQuietly(3000L);
            }
         } catch (InterruptedException var5) {
            Thread.currentThread().interrupt();
            break;
         } catch (MapShareClient.ShareRejectedException var6) {
            if (isCurrentShare(code)) {
               shareError = var6.getMessage();
               shareStatus = MapShareClient.ShareStatus.ERROR;
               VoxyMapClient.LOGGER.warn("[VoxyMap] Map share {} cannot start: {}", code, var6.getMessage());
            }
            break;
         } catch (IOException var7) {
            if (isCurrentShare(code)) {
               shareError = var7.toString();
               shareStatus = MapShareClient.ShareStatus.ERROR;
               VoxyMapClient.LOGGER.warn("[VoxyMap] Map share attempt failed for code {}: {}", code, var7.toString());
               sleepQuietly(3000L);
               continue;
            }
            break;
         } catch (RuntimeException var8) {
            if (isCurrentShare(code)) {
               shareError = var8.toString();
               shareStatus = MapShareClient.ShareStatus.ERROR;
               VoxyMapClient.LOGGER.warn("[VoxyMap] Map share attempt failed with unexpected error for code {}: {}", code, var8.toString());
               sleepQuietly(3000L);
               continue;
            }
            break;
         }
      }
   }

   private static boolean sendOnce(WorldIdentifier worldId, MapShareBounds bounds, String baseUrl, String code) throws IOException, InterruptedException {
      shareSectionsSentThisAttempt = 0;
      shareSectionsTotalThisAttempt = 0;
      shareEstimatedBytes = 0L;
      long sectionCount = VoxySectionBridge.exportedSectionCount(worldId, bounds);
      if (sectionCount > 250000L) {
         throw new MapShareClient.ShareRejectedException("Selected area has " + sectionCount + " explored sections; at most 250000 can be shared at once");
      } else {
         long estimatedBytes = MapShareProtocolLimits.estimatedBytes(sectionCount * 262144L);
         HttpRequest waitRequest = HttpRequest.newBuilder(URI.create(baseUrl + "/relay/" + code + "/wait"))
            .header("X-VoxyMap-Estimated-Bytes", Long.toString(estimatedBytes))
            .timeout(TRANSFER_REQUEST_TIMEOUT)
            .POST(BodyPublishers.noBody())
            .build();
         shareStatus = MapShareClient.ShareStatus.WAITING;
         HttpResponse<Void> waitResponse = HTTP.send(waitRequest, BodyHandlers.discarding());
         if (waitResponse.statusCode() == 408) {
            return true;
         } else if (waitResponse.statusCode() != 200) {
            shareError = "HTTP " + waitResponse.statusCode();
            shareStatus = MapShareClient.ShareStatus.ERROR;
            return false;
         } else {
            String token = waitResponse.headers().firstValue("X-VoxyMap-Sender-Token").orElse(null);
            if (token == null) {
               shareError = "Relay server did not return a sender token";
               shareStatus = MapShareClient.ShareStatus.ERROR;
               return false;
            } else {
               shareEstimatedBytes = estimatedBytes;
               shareStatus = MapShareClient.ShareStatus.AWAITING_CONFIRMATION;
               Boolean confirmed = pollForReceiverDecision(baseUrl, code, token);
               if (confirmed != null && confirmed) {
                  PipedOutputStream pipeOut = new PipedOutputStream();
                  PipedInputStream pipeIn = new PipedInputStream(pipeOut, 65536);
                  AtomicReference<Throwable> exportFailure = new AtomicReference<>();
                  Thread writer = new Thread(() -> {
                     try {
                        DataOutputStream out = new DataOutputStream(new GZIPOutputStream(new BufferedOutputStream(pipeOut, 65536)));
                        writeExport(out, worldId, bounds, code);
                        out.close();
                     } catch (RuntimeException | LinkageError | IOException var9x) {
                        exportFailure.set(var9x);

                        try {
                           pipeIn.close();
                        } catch (IOException var8x) {
                           var9x.addSuppressed(var8x);
                        }
                     }
                  }, "VoxyMap-MapShare-Export");
                  writer.setDaemon(true);
                  writer.start();
                  HttpRequest dataRequest = HttpRequest.newBuilder(URI.create(baseUrl + "/relay/" + code))
                     .header("X-VoxyMap-Sender-Token", token)
                     .timeout(TRANSFER_REQUEST_TIMEOUT)
                     .POST(BodyPublishers.ofInputStream(() -> pipeIn))
                     .build();
                  shareStatus = MapShareClient.ShareStatus.SENDING;

                  HttpResponse<Void> dataResponse;
                  try {
                     dataResponse = HTTP.send(dataRequest, BodyHandlers.discarding());
                  } catch (IOException var24) {
                     Throwable failure = exportFailure.get();
                     if (failure == null) {
                        throw var24;
                     }

                     IOException wrapped = new IOException("Map export failed: " + failure, failure);
                     wrapped.addSuppressed(var24);
                     throw wrapped;
                  } finally {
                     pipeIn.close();
                     writer.interrupt();
                     writer.join(1000L);
                  }

                  Throwable failure = exportFailure.get();
                  if (failure != null && isCurrentShare(code)) {
                     throw new IOException("Map export failed: " + failure, failure);
                  } else if (dataResponse.statusCode() == 200) {
                     shareCompletedCount++;
                     shareError = null;
                     return true;
                  } else {
                     shareError = "HTTP " + dataResponse.statusCode();
                     shareStatus = MapShareClient.ShareStatus.ERROR;
                     return false;
                  }
               } else {
                  return true;
               }
            }
         }
      }
   }

   private static Boolean pollForReceiverDecision(String baseUrl, String code, String token) throws InterruptedException {
      for (long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(130L); isCurrentShare(code) && System.nanoTime() < deadline; Thread.sleep(400L)) {
         try {
            HttpRequest statusRequest = HttpRequest.newBuilder(URI.create(baseUrl + "/relay/" + code + "/status"))
               .header("X-VoxyMap-Sender-Token", token)
               .timeout(CONTROL_REQUEST_TIMEOUT)
               .GET()
               .build();
            HttpResponse<String> statusResponse = HTTP.send(statusRequest, BodyHandlers.ofString());
            if (statusResponse.statusCode() == 404) {
               return null;
            }

            if (statusResponse.statusCode() == 200) {
               String body = statusResponse.body();
               if (body.contains("declined=true")) {
                  return false;
               }

               if (body.contains("confirmed=true")) {
                  return true;
               }
            }
         } catch (IOException var8) {
         }
      }

      return null;
   }

   /** Ключ измерения мира Voxy, например «minecraft:overworld»; пусто, если неизвестен. */
   static String dimensionKey(WorldIdentifier worldId) {
      return worldId != null && worldId.key != null ? worldId.key.identifier().toString() : "";
   }

   private static void writeExport(DataOutputStream out, WorldIdentifier worldId, MapShareBounds bounds, String code) throws IOException {
      out.writeInt(MAGIC);
      out.writeByte(PROTOCOL_VERSION);
      out.writeUTF(dimensionKey(worldId));
      List<VoxySectionBridge.MappingRow> mappings = VoxySectionBridge.exportMappings(worldId);
      out.writeInt(MapShareProtocolLimits.mappingCount(mappings.size()));
      long mappingBytes = 0L;

      for (VoxySectionBridge.MappingRow row : mappings) {
         out.writeInt(row.packedKey());
         int rowLength = MapShareProtocolLimits.mappingRowLength(row.data().length, mappingBytes);
         out.writeInt(rowLength);
         out.write(row.data());
         mappingBytes += rowLength;
      }

      long sectionCount = VoxySectionBridge.exportedSectionCount(worldId, bounds);
      VoxyMapClient.LOGGER
         .info(
            "[VoxyMap] Map share {}: exporting {} explored level-0 sections{} ({} block/biome mapping rows)",
            new Object[]{code, sectionCount, bounds == null ? "" : " inside " + bounds, mappings.size()}
         );

      long chunkSectionCount;
      try {
         chunkSectionCount = Math.multiplyExact(sectionCount, 8L);
      } catch (ArithmeticException var14) {
         throw new IOException("Map-share section count overflow", var14);
      }

      if (chunkSectionCount > 2147483647L) {
         throw new IOException("Map-share selection contains too many sections");
      } else {
         int total = MapShareProtocolLimits.declaredSectionCount((int)chunkSectionCount);
         shareSectionsTotalThisAttempt = total;
         out.writeInt(total);
         int[] sent = new int[]{0};
         for (long sectionKey : VoxySectionBridge.exportedSectionKeys(worldId, bounds, total / 8 + 1)) {
            if (!isCurrentShare(code) || Thread.currentThread().isInterrupted() || sent[0] + 8 > total) {
               break;
            }

            long[] data = VoxySectionBridge.exportSectionData(worldId, sectionKey);
            if (data == null) {
               // секции нет; если закрылся сам мир Voxy — отдача невозможна
               if (VoxySectionBridge.liveEngine(worldId) == null) {
                  throw new IOException("The Voxy world closed during the map share");
               }

               continue;
            }

            int wx = WorldEngine.getX(sectionKey);
            int wy = WorldEngine.getY(sectionKey);
            int wz = WorldEngine.getZ(sectionKey);
            long[][] chunks = VoxySectionBridge.splitIntoChunkSections(data);
            for (int sub = 0; sub < 8; sub++) {
               int chunkX = wx << 1 | sub & 1;
               int chunkZ = wz << 1 | sub >> 1 & 1;
               int chunkY = wy << 1 | sub >> 2 & 1;
               out.writeInt(chunkX);
               out.writeInt(chunkY);
               out.writeInt(chunkZ);
               for (long voxel : chunks[sub]) {
                  out.writeLong(voxel);
               }

               sent[0]++;
               shareSectionsSentThisAttempt = sent[0];
               if (sent[0] % 2000 == 0) {
                  VoxyMapClient.LOGGER.info("[VoxyMap] Map share {}: sent {} chunk-sections so far", code, sent[0]);
               }
            }
         }

         if (isCurrentShare(code) && !Thread.currentThread().isInterrupted()) {
            out.writeInt(Integer.MIN_VALUE);
            VoxyMapClient.LOGGER.info("[VoxyMap] Map share {}: export finished, {} chunk-sections total", code, sent[0]);
         } else {
            throw new IOException("Map share stopped before the export finished");
         }
      }
   }

   public static MapShareClient.ReceiveStatus receiveStatus() {
      return receiveStatus;
   }

   public static int receiveImportedCount() {
      return receiveImportedCount;
   }

   public static int receiveSkippedCount() {
      return receiveSkippedCount;
   }

   public static int receiveTotalCount() {
      return receiveTotalCount;
   }

   public static String receiveError() {
      return receiveError;
   }

   public static long receiveEstimatedBytes() {
      return receiveEstimatedBytes;
   }

   public static void startReceiving(Minecraft minecraft, String serverAddress, String code) {
      WorldIdentifier worldId = VoxySectionBridge.currentWorldIdentifier(minecraft);
      if (worldId != null) {
         cancelActiveReceiveTask();
         int session = ++receiveSession;
         receiveStatus = MapShareClient.ReceiveStatus.CONNECTING;
         receiveImportedCount = 0;
         receiveSkippedCount = 0;
         receiveTotalCount = 0;
         receiveEstimatedBytes = 0L;
         receiveError = null;
         receivingWorldId = worldId;
         String baseUrl = normalize(serverAddress);
         receivingBaseUrl = baseUrl;
         receivingCode = code;
         receivingToken = null;
         activeReceiveTask = WORKERS.submit(() -> receiveInfoOnce(session, baseUrl, code));
      }
   }

   public static void stopReceiving() {
      cancelActiveReceiveTask();
      receiveSession++;
      receiveStatus = MapShareClient.ReceiveStatus.IDLE;
      receivingWorldId = null;
      receivingBaseUrl = null;
      receivingCode = null;
      receivingToken = null;
   }

   private static void cancelActiveReceiveTask() {
      Future<?> task = activeReceiveTask;
      if (task != null) {
         task.cancel(true);
         activeReceiveTask = null;
      }
   }

   private static boolean isCurrentReceive(int session) {
      return session == receiveSession;
   }

   private static synchronized void setReceiveStatus(int session, MapShareClient.ReceiveStatus status) {
      if (isCurrentReceive(session)) {
         receiveStatus = status;
      }
   }

   private static synchronized void failReceive(int session, String error) {
      if (isCurrentReceive(session)) {
         receiveError = error;
         receiveStatus = MapShareClient.ReceiveStatus.ERROR;
      }
   }

   private static void receiveInfoOnce(int session, String baseUrl, String code) {
      try {
         HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/relay/" + code + "/info")).timeout(CONTROL_REQUEST_TIMEOUT).GET().build();
         HttpResponse<Void> response = HTTP.send(request, BodyHandlers.discarding());
         if (response.statusCode() != 200) {
            failReceive(session, "HTTP " + response.statusCode());
            return;
         }

         String token = response.headers().firstValue("X-VoxyMap-Receiver-Token").orElse(null);
         if (token == null) {
            failReceive(session, "Relay server did not return a receiver token");
            return;
         }

         long estimatedBytes = MapShareProtocolLimits.estimatedBytes(response.headers().firstValue("X-VoxyMap-Estimated-Bytes").orElse("0"));
         synchronized (MapShareClient.class) {
            if (!isCurrentReceive(session)) {
               return;
            }

            receiveEstimatedBytes = estimatedBytes;
            receivingToken = token;
            receiveStatus = MapShareClient.ReceiveStatus.AWAITING_CONFIRMATION;
         }
      } catch (InterruptedException var11) {
         Thread.currentThread().interrupt();
         setReceiveStatus(session, MapShareClient.ReceiveStatus.IDLE);
      } catch (Exception var12) {
         failReceive(session, var12.toString());
         VoxyMapClient.LOGGER.warn("[VoxyMap] Map receive info for code {} failed: {}", code, var12.toString());
      }
   }

   public static void confirmReceive(Minecraft minecraft) {
      if (receiveStatus == MapShareClient.ReceiveStatus.AWAITING_CONFIRMATION) {
         int session = receiveSession;
         WorldIdentifier worldId = receivingWorldId;
         String baseUrl = receivingBaseUrl;
         String code = receivingCode;
         String token = receivingToken;
         receiveStatus = MapShareClient.ReceiveStatus.CONNECTING;
         activeReceiveTask = WORKERS.submit(
            () -> {
               try {
                  HttpRequest confirmRequest = HttpRequest.newBuilder(URI.create(baseUrl + "/relay/" + code + "/confirm"))
                     .header("X-VoxyMap-Receiver-Token", token)
                     .timeout(CONTROL_REQUEST_TIMEOUT)
                     .POST(BodyPublishers.noBody())
                     .build();
                  HttpResponse<Void> confirmResponse = HTTP.send(confirmRequest, BodyHandlers.discarding());
                  if (confirmResponse.statusCode() != 200) {
                     failReceive(session, "HTTP " + confirmResponse.statusCode());
                     return;
                  }

                  receiveDataOnce(session, minecraft, worldId, baseUrl, code, token);
               } catch (InterruptedException var8) {
                  Thread.currentThread().interrupt();
                  setReceiveStatus(session, MapShareClient.ReceiveStatus.IDLE);
               } catch (Exception var9) {
                  failReceive(session, var9.toString());
                  VoxyMapClient.LOGGER.warn("[VoxyMap] Map receive confirm for code {} failed: {}", code, var9.toString());
               }
            }
         );
      }
   }

   public static void declineReceive() {
      if (receiveStatus == MapShareClient.ReceiveStatus.AWAITING_CONFIRMATION) {
         String baseUrl = receivingBaseUrl;
         String code = receivingCode;
         String token = receivingToken;
         stopReceiving();
         WORKERS.submit(
            () -> {
               try {
                  HttpRequest declineRequest = HttpRequest.newBuilder(URI.create(baseUrl + "/relay/" + code + "/decline"))
                     .header("X-VoxyMap-Receiver-Token", token)
                     .timeout(CONTROL_REQUEST_TIMEOUT)
                     .POST(BodyPublishers.noBody())
                     .build();
                  HTTP.send(declineRequest, BodyHandlers.discarding());
               } catch (InterruptedException | IOException var4) {
                  if (var4 instanceof InterruptedException) {
                     Thread.currentThread().interrupt();
                  }

                  VoxyMapClient.LOGGER.warn("[VoxyMap] Map receive decline for code {} failed: {}", code, var4.toString());
               }
            }
         );
      }
   }

   private static void receiveDataOnce(int session, Minecraft minecraft, WorldIdentifier worldId, String baseUrl, String code, String token) {
      try {
         HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/relay/" + code))
            .header("X-VoxyMap-Receiver-Token", token)
            .timeout(TRANSFER_REQUEST_TIMEOUT)
            .GET()
            .build();
         HttpResponse<InputStream> response = HTTP.send(request, BodyHandlers.ofInputStream());
         if (response.statusCode() != 200) {
            response.body().close();
            failReceive(session, "HTTP " + response.statusCode());
            return;
         }

         setReceiveStatus(session, MapShareClient.ReceiveStatus.RECEIVING);
         DataInputStream in = new DataInputStream(
            MapShareProtocolLimits.limitDecompressed(new GZIPInputStream(new BufferedInputStream(response.body(), 65536)))
         );

         try {
            readImport(session, minecraft, worldId, in, code);
         } catch (Throwable var13) {
            try {
               in.close();
            } catch (Throwable var12) {
               var13.addSuppressed(var12);
            }

            throw var13;
         }

         in.close();
         boolean finished;
         synchronized (MapShareClient.class) {
            finished = isCurrentReceive(session) && receiveStatus == MapShareClient.ReceiveStatus.RECEIVING;
            if (finished) {
               receiveStatus = MapShareClient.ReceiveStatus.DONE;
            }
         }

         VoxyMapClient.LOGGER
            .info(
               "[VoxyMap] Map receive {}: {}, {} imported, {} already had",
               new Object[]{code, finished ? "done" : "stopped", receiveImportedCount, receiveSkippedCount}
            );
      } catch (InterruptedException var15) {
         Thread.currentThread().interrupt();
         setReceiveStatus(session, MapShareClient.ReceiveStatus.IDLE);
      } catch (Exception var16) {
         if (!isCurrentReceive(session)) {
            return;
         }

         failReceive(session, var16.toString());
         VoxyMapClient.LOGGER.warn("[VoxyMap] Map receive for code {} failed: {}", code, var16.toString());
      }
   }

   private static void readImport(int session, Minecraft minecraft, WorldIdentifier worldId, DataInputStream in, String code) throws IOException {
      int magic = in.readInt();
      if (magic != 1447903568) {
         throw new IOException("Not a VoxyMap terrain stream");
      } else {
         int version = in.readUnsignedByte();
         if (version >= 2 && version <= PROTOCOL_VERSION) {
            if (version >= FIRST_VERSION_WITH_DIMENSION) {
               // карта чужого измерения не должна лечь в наше
               String senderDimension = in.readUTF();
               String here = dimensionKey(worldId);
               if (!senderDimension.equals(here)) {
                  throw new IOException("The shared map is from " + senderDimension + ", but you are in " + here);
               }
            }

            int mappingCount = MapShareProtocolLimits.mappingCount(in.readInt());
            List<VoxySectionBridge.MappingRow> mappings = new ArrayList<>(mappingCount);
            long mappingBytes = 0L;

            for (int i = 0; i < mappingCount; i++) {
               int key = in.readInt();
               int length = MapShareProtocolLimits.mappingRowLength(in.readInt(), mappingBytes);
               byte[] data = new byte[length];
               in.readFully(data);
               mappings.add(new VoxySectionBridge.MappingRow(key, data));
               mappingBytes += length;
            }

            VoxySectionBridge.IdTranslation translation = VoxySectionBridge.buildTranslation(minecraft, worldId, mappings);
            int declaredTotal = version >= 3 ? MapShareProtocolLimits.declaredSectionCount(in.readInt()) : 0;
            if (isCurrentReceive(session)) {
               receiveTotalCount = declaredTotal;
               VoxyMapClient.LOGGER
                  .info(
                     "[VoxyMap] Map receive {}: got {} mapping rows (sender protocol v{}), importing{}...",
                     new Object[]{code, mappings.size(), version, declaredTotal > 0 ? " up to " + declaredTotal + " sections" : ""}
                  );
               Map<VoxySectionBridge.WorldSectionKey, Integer> occupiedMaskCache = new HashMap<>();
               long[] voxels = new long[4096];
               int sectionIndex = 0;
               int imported = 0;
               int skipped = 0;

               while (isCurrentReceive(session) && receiveStatus == MapShareClient.ReceiveStatus.RECEIVING) {
                  int chunkX;
                  try {
                     chunkX = in.readInt();
                  } catch (EOFException var22) {
                     if (version < 4) {
                        break;
                     }

                     throw new IOException("Map-share stream ended before the sender finished", var22);
                  }

                  if (version >= 4 && chunkX == Integer.MIN_VALUE) {
                     break;
                  }

                  int chunkY = in.readInt();
                  int chunkZ = in.readInt();
                  MapShareProtocolLimits.sectionIndex(sectionIndex, declaredTotal);
                  MapShareProtocolLimits.coordinates(chunkX, chunkY, chunkZ);

                  for (int i = 0; i < voxels.length; i++) {
                     voxels[i] = in.readLong();
                  }

                  if (!isCurrentReceive(session)) {
                     break;
                  }

                  if (VoxySectionBridge.importChunkSection(worldId, chunkX, chunkY, chunkZ, voxels, translation, occupiedMaskCache)) {
                     imported++;
                  } else {
                     skipped++;
                  }

                  if (isCurrentReceive(session)) {
                     receiveImportedCount = imported;
                     receiveSkippedCount = skipped;
                  }

                  sectionIndex++;
                  if ((imported + skipped) % 2000 == 0) {
                     VoxyMapClient.LOGGER.info("[VoxyMap] Map receive {}: {} imported, {} already had, still going...", new Object[]{code, imported, skipped});
                  }
               }
            }
         } else {
            throw new IOException("Unsupported protocol version " + version);
         }
      }
   }

   private static void sleepQuietly(long millis) {
      try {
         Thread.sleep(millis);
      } catch (InterruptedException var3) {
         Thread.currentThread().interrupt();
      }
   }

   private static String generateCode() {
      return String.format(Locale.ROOT, "%06d", new SecureRandom().nextInt(1000000));
   }

   private static String normalize(String address) {
      String trimmed = address.trim();

      while (trimmed.endsWith("/")) {
         trimmed = trimmed.substring(0, trimmed.length() - 1);
      }

      if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
         trimmed = "http://" + trimmed;
      }

      return trimmed;
   }

   public static enum ReceiveStatus {
      IDLE,
      CONNECTING,
      AWAITING_CONFIRMATION,
      RECEIVING,
      DONE,
      ERROR;
   }

   private static final class ShareRejectedException extends IOException {
      private ShareRejectedException(String message) {
         super(message);
      }
   }

   public static enum ShareStatus {
      IDLE,
      WAITING,
      AWAITING_CONFIRMATION,
      SENDING,
      ERROR;
   }
}
