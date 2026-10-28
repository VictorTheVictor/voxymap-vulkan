package dev.aell.voxymapaddon.client.ui;

import java.util.HashMap;
import java.util.Map;

/**
 * Анимации экрана: значение плывёт к цели по экспоненте с длительностью в миллисекундах,
 * пружина даёт лёгкий перелёт (как «жидкое» стекло AellUI). Ключ — любой объект/строка.
 * Первый запрос ключа возвращает цель сразу, поэтому при открытии ничего не «съезжается».
 */
public final class Fx {
   private static final class Slot {
      float value;
      float velocity;
      long stamp;
      boolean seen;
   }

   private final Map<Object, Slot> slots = new HashMap<>();
   private long now = System.nanoTime();
   private float dt;
   private float glideDt;
   private float typicalDt;

   /** Начало кадра: считает прошедшее время. */
   public void frame() {
      long t = System.nanoTime();
      this.dt = Math.min(0.1F, (t - this.now) / 1.0E9F);
      this.now = t;
      // одиночный тяжёлый кадр (смена 3D/2D) считается за обычный: иначе анимация перескакивает треть пути;
      // ровно низкий FPS — не провал, ход идёт по настоящему времени
      if (this.typicalDt <= 0.0F) {
         this.typicalDt = this.dt;
      }

      this.glideDt = Math.min(this.dt, Math.max(1.0F / 60.0F, this.typicalDt * 2.0F));
      this.typicalDt += (this.dt - this.typicalDt) * 0.2F;
   }

   public float dt() {
      return this.dt;
   }

   /** Плавное приближение к цели (smoothstep на выдаче). */
   public float ease(Object key, float target, float durationMs) {
      Slot s = this.slots.computeIfAbsent(key, k -> new Slot());
      if (!s.seen) {
         s.seen = true;
         s.value = target;
         return target;
      }

      float k = Math.min(1.0F, this.dt * 1000.0F / Math.max(1.0F, durationMs));
      s.value += (target - s.value) * k;
      if (Math.abs(target - s.value) < 0.002F) {
         s.value = target;
      }

      float t = Math.max(0.0F, Math.min(1.0F, s.value));
      return s.value == target ? target : s.value;
   }

   /**
    * Ход по времени: линейно от 0 к 1 (или обратно) ровно за durationMs, кривую накладывает вызывающий. В отличие от
    * {@link #ease} не пролетает почти весь путь в первые кадры и не ползёт в конце. Кадр, вдвое длиннее
    * обычного, считается обычным: тяжёлый кадр (смена 3D/2D) не съедает кусок анимации. first — значение при первом запросе ключа.
    */
   public float glide(Object key, float target, float durationMs, float first) {
      Slot s = this.slots.computeIfAbsent(key, k -> new Slot());
      if (!s.seen) {
         s.seen = true;
         s.value = first;
      }

      float step = this.glideDt * 1000.0F / Math.max(1.0F, durationMs);
      s.value = target > s.value ? Math.min(target, s.value + step) : Math.max(target, s.value - step);
      return s.value;
   }

   /** Плавный разгон и торможение (кубическая), t в 0..1. */
   public static float inOut(float t) {
      t = Math.max(0.0F, Math.min(1.0F, t));
      return t < 0.5F ? 4.0F * t * t * t : 1.0F - (float)Math.pow(-2.0F * t + 2.0F, 3.0) / 2.0F;
   }

   /** Пружина: response — время отклика (мс), damping 0..1 (1 — без перелёта). */
   public float spring(Object key, float target, float responseMs, float damping) {
      Slot s = this.slots.computeIfAbsent(key, k -> new Slot());
      if (!s.seen) {
         s.seen = true;
         s.value = target;
         return target;
      }

      float omega = (float)(2.0 * Math.PI / (Math.max(20.0F, responseMs) / 1000.0F));
      float zeta = Math.max(0.2F, Math.min(1.2F, damping));
      float step = Math.min(this.dt, 0.033F);
      int sub = Math.max(1, (int)Math.ceil(step / 0.004F));
      float h = step / sub;
      for (int i = 0; i < sub; i++) {
         float accel = omega * omega * (target - s.value) - 2.0F * zeta * omega * s.velocity;
         s.velocity += accel * h;
         s.value += s.velocity * h;
      }

      if (Math.abs(target - s.value) < 0.0015F && Math.abs(s.velocity) < 0.01F) {
         s.value = target;
         s.velocity = 0.0F;
      }

      return s.value;
   }

   /** Сброс ключа: следующий запрос снова прыгнет в цель. */
   public void forget(Object key) {
      this.slots.remove(key);
   }
}
