package dev.aell.voxymapaddon.client.nav;

import java.util.Arrays;

/** Двоичная куча состояний A* с ключом float (без объектов на каждый шаг). */
final class StateHeap {
   private int[] states;
   private float[] keys;
   private int size;

   StateHeap(int capacity) {
      this.states = new int[Math.max(16, capacity)];
      this.keys = new float[this.states.length];
   }

   void clear() {
      this.size = 0;
   }

   boolean isEmpty() {
      return this.size == 0;
   }

   float peekKey() {
      return this.keys[0];
   }

   void push(int state, float key) {
      if (this.size == this.states.length) {
         this.states = Arrays.copyOf(this.states, this.size * 2);
         this.keys = Arrays.copyOf(this.keys, this.size * 2);
      }
      int at = this.size++;
      while (at > 0) {
         int up = (at - 1) >>> 1;
         if (this.keys[up] <= key) {
            break;
         }
         this.states[at] = this.states[up];
         this.keys[at] = this.keys[up];
         at = up;
      }
      this.states[at] = state;
      this.keys[at] = key;
   }

   int pop() {
      int top = this.states[0];
      this.size--;
      if (this.size == 0) {
         return top;
      }
      int lastState = this.states[this.size];
      float lastKey = this.keys[this.size];
      int at = 0;
      while (true) {
         int child = at * 2 + 1;
         if (child >= this.size) {
            break;
         }
         if (child + 1 < this.size && this.keys[child + 1] < this.keys[child]) {
            child++;
         }
         if (this.keys[child] >= lastKey) {
            break;
         }
         this.states[at] = this.states[child];
         this.keys[at] = this.keys[child];
         at = child;
      }
      this.states[at] = lastState;
      this.keys[at] = lastKey;
      return top;
   }
}
