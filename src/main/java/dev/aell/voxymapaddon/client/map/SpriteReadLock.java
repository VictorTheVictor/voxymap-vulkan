package dev.aell.voxymapaddon.client.map;

import java.util.concurrent.locks.ReentrantReadWriteLock;

/** Читатели originalImage берут readLock, закрытие SpriteContents — writeLock. */
public final class SpriteReadLock {
   public static final ReentrantReadWriteLock LOCK = new ReentrantReadWriteLock();

   private SpriteReadLock() {
   }
}
