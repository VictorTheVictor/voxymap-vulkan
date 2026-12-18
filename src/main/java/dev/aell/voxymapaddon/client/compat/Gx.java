package dev.aell.voxymapaddon.client.compat;

import java.nio.ByteBuffer;
import org.lwjgl.opengl.*;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

/**
 * GL entry points used by the addon's own rendering (ore mask, roof cut uniforms, focus edge, window map).
 * With the voxy-vulkan fork present every call goes through its VGL facade, which is real OpenGL on the OpenGL
 * backend and Voxy's Vulkan emulation on the Vulkan backend, so these features work on both. Without it (another
 * Voxy build) the calls go straight to OpenGL.
 */
public final class Gx {
   /** The voxy-vulkan fork's GL facade is on the classpath. */
   public static final boolean VGL = present("me.cortex.voxy.client.core.gl.vgl.VGL");

   private Gx() {
   }

   private static boolean present(String name) {
      try {
         Class.forName(name, false, Gx.class.getClassLoader());
         return true;
      } catch (ClassNotFoundException | LinkageError e) {
         return false;
      }
   }

   /** Minecraft runs on Vulkan and the calls here are emulated by Voxy. */
   public static boolean vulkan() {
      return VGL && V.vk();
   }

   /** GL name of a Minecraft texture view for the calls here (on Vulkan, registered with Voxy's emulation). */
   public static int textureName(com.mojang.renderpearl.api.textures.GpuTextureView view) {
      if (vulkan()) {
         return V.external(view);
      }
      return ((com.mojang.renderpearl.backend.opengl.GlTextureView) view).glId();
   }

   /** On Vulkan: gives Minecraft back the render pass Voxy's emulation may have suspended to record our work. */
   public static void endVulkanWork() {
      if (vulkan()) {
         V.resume();
      }
   }

   public static void glTextureSubImage2D(int texture, int level, int x, int y, int w, int h, int format, int type, ByteBuffer pixels) {
      if (VGL) {
         V.texSub(texture, level, x, y, w, h, format, type, MemoryUtil.memAddress(pixels));
      } else {
         GL45C.glTextureSubImage2D(texture, level, x, y, w, h, format, type, pixels);
      }
   }

   public static void glClearNamedFramebufferfv(int framebuffer, int buffer, int drawbuffer, float[] value) {
      if (VGL) {
         try (MemoryStack stack = MemoryStack.stackPush()) {
            V.clearfv(framebuffer, buffer, drawbuffer, MemoryUtil.memAddress(stack.floats(value)));
         }
      } else {
         GL45C.glClearNamedFramebufferfv(framebuffer, buffer, drawbuffer, value);
      }
   }

   public static int glGetUniformLocation(int program, CharSequence name) {
      if (VGL) {
         return V.glGetUniformLocation(program, name);
      } else {
         return GL20C.glGetUniformLocation(program, name);
      }
   }

   public static int glGetInteger(int pname) {
      if (VGL) {
         return V.glGetInteger(pname);
      } else {
         return GL11C.glGetInteger(pname);
      }
   }

   public static void glProgramUniform1f(int program, int location, float v) {
      if (VGL) {
         V.glProgramUniform1f(program, location, v);
      } else {
         GL41C.glProgramUniform1f(program, location, v);
      }
   }

   public static void glProgramUniform1i(int program, int location, int v) {
      if (VGL) {
         V.glProgramUniform1i(program, location, v);
      } else {
         GL41C.glProgramUniform1i(program, location, v);
      }
   }

   public static void glProgramUniform2f(int program, int location, float a, float b) {
      if (VGL) {
         V.glProgramUniform2f(program, location, a, b);
      } else {
         GL41C.glProgramUniform2f(program, location, a, b);
      }
   }

   public static void glProgramUniform3f(int program, int location, float a, float b, float c) {
      if (VGL) {
         V.glProgramUniform3f(program, location, a, b, c);
      } else {
         GL41C.glProgramUniform3f(program, location, a, b, c);
      }
   }

   public static void glTextureParameteri(int texture, int pname, int value) {
      if (VGL) {
         V.glTextureParameteri(texture, pname, value);
      } else {
         GL45C.glTextureParameteri(texture, pname, value);
      }
   }

   public static void glBindFramebuffer(int target, int framebuffer) {
      if (VGL) {
         V.glBindFramebuffer(target, framebuffer);
      } else {
         GL30C.glBindFramebuffer(target, framebuffer);
      }
   }

   public static void glBindTextureUnit(int unit, int texture) {
      if (VGL) {
         V.glBindTextureUnit(unit, texture);
      } else {
         GL45C.glBindTextureUnit(unit, texture);
      }
   }

   public static void glDisable(int cap) {
      if (VGL) {
         V.glDisable(cap);
      } else {
         GL11C.glDisable(cap);
      }
   }

   public static void glEnable(int cap) {
      if (VGL) {
         V.glEnable(cap);
      } else {
         GL11C.glEnable(cap);
      }
   }

   public static boolean glIsEnabled(int cap) {
      if (VGL) {
         return V.glIsEnabled(cap);
      } else {
         return GL11C.glIsEnabled(cap);
      }
   }

   public static void glNamedFramebufferTexture(int framebuffer, int attachment, int texture, int level) {
      if (VGL) {
         V.glNamedFramebufferTexture(framebuffer, attachment, texture, level);
      } else {
         GL45C.glNamedFramebufferTexture(framebuffer, attachment, texture, level);
      }
   }

   public static void glUseProgram(int program) {
      if (VGL) {
         V.glUseProgram(program);
      } else {
         GL20C.glUseProgram(program);
      }
   }

   public static void glActiveTexture(int texture) {
      if (VGL) {
         V.glActiveTexture(texture);
      } else {
         GL13C.glActiveTexture(texture);
      }
   }

   public static int glCreateFramebuffers() {
      if (VGL) {
         return V.glCreateFramebuffers();
      } else {
         return GL45C.glCreateFramebuffers();
      }
   }

   public static void glDrawArrays(int mode, int first, int count) {
      if (VGL) {
         V.glDrawArrays(mode, first, count);
      } else {
         GL11C.glDrawArrays(mode, first, count);
      }
   }

   public static void glBindSampler(int unit, int sampler) {
      if (VGL) {
         V.glBindSampler(unit, sampler);
      } else {
         GL33C.glBindSampler(unit, sampler);
      }
   }

   public static void glUniform2f(int location, float a, float b) {
      if (VGL) {
         V.glUniform2f(location, a, b);
      } else {
         GL20C.glUniform2f(location, a, b);
      }
   }

   public static void glUniform3f(int location, float a, float b, float c) {
      if (VGL) {
         V.glUniform3f(location, a, b, c);
      } else {
         GL20C.glUniform3f(location, a, b, c);
      }
   }

   public static void glUniform1f(int location, float v) {
      if (VGL) {
         V.glUniform1f(location, v);
      } else {
         GL20C.glUniform1f(location, v);
      }
   }

   public static void glUniform1i(int location, int v) {
      if (VGL) {
         V.glUniform1i(location, v);
      } else {
         GL20C.glUniform1i(location, v);
      }
   }

   public static void glDeleteTextures(int texture) {
      if (VGL) {
         V.glDeleteTextures(texture);
      } else {
         GL11C.glDeleteTextures(texture);
      }
   }

   public static void glColorMask(boolean r, boolean g, boolean b, boolean a) {
      if (VGL) {
         V.glColorMask(r, g, b, a);
      } else {
         GL11C.glColorMask(r, g, b, a);
      }
   }

   public static void glTextureStorage2D(int texture, int levels, int internalFormat, int width, int height) {
      if (VGL) {
         V.glTextureStorage2D(texture, levels, internalFormat, width, height);
      } else {
         GL45C.glTextureStorage2D(texture, levels, internalFormat, width, height);
      }
   }

   public static int glCreateTextures(int target) {
      if (VGL) {
         return V.glCreateTextures(target);
      } else {
         return GL45C.glCreateTextures(target);
      }
   }

   public static void glBindVertexArray(int array) {
      if (VGL) {
         V.glBindVertexArray(array);
      } else {
         GL30C.glBindVertexArray(array);
      }
   }

   public static void glDeleteShader(int shader) {
      if (VGL) {
         V.glDeleteShader(shader);
      } else {
         GL20C.glDeleteShader(shader);
      }
   }

   public static void glAttachShader(int program, int shader) {
      if (VGL) {
         V.glAttachShader(program, shader);
      } else {
         GL20C.glAttachShader(program, shader);
      }
   }

   public static void glBindBuffer(int target, int buffer) {
      if (VGL) {
         V.glBindBuffer(target, buffer);
      } else {
         GL15C.glBindBuffer(target, buffer);
      }
   }

   public static void glViewport(int x, int y, int w, int h) {
      if (VGL) {
         V.glViewport(x, y, w, h);
      } else {
         GL11C.glViewport(x, y, w, h);
      }
   }

   public static void glPixelStorei(int pname, int param) {
      if (VGL) {
         V.glPixelStorei(pname, param);
      } else {
         GL11C.glPixelStorei(pname, param);
      }
   }

   public static void glNamedRenderbufferStorage(int renderbuffer, int internalFormat, int w, int h) {
      if (VGL) {
         V.glNamedRenderbufferStorage(renderbuffer, internalFormat, w, h);
      } else {
         GL45C.glNamedRenderbufferStorage(renderbuffer, internalFormat, w, h);
      }
   }

   public static void glNamedFramebufferRenderbuffer(int framebuffer, int attachment, int target, int renderbuffer) {
      if (VGL) {
         V.glNamedFramebufferRenderbuffer(framebuffer, attachment, target, renderbuffer);
      } else {
         GL45C.glNamedFramebufferRenderbuffer(framebuffer, attachment, target, renderbuffer);
      }
   }

   public static void glGenerateTextureMipmap(int texture) {
      if (VGL) {
         V.glGenerateTextureMipmap(texture);
      } else {
         GL45C.glGenerateTextureMipmap(texture);
      }
   }

   public static int glCreateVertexArrays() {
      if (VGL) {
         return V.glCreateVertexArrays();
      } else {
         return GL45C.glCreateVertexArrays();
      }
   }

   public static int glCreateRenderbuffers() {
      if (VGL) {
         return V.glCreateRenderbuffers();
      } else {
         return GL45C.glCreateRenderbuffers();
      }
   }

   public static void glClearNamedFramebufferfi(int framebuffer, int buffer, int drawbuffer, float depth, int stencil) {
      if (VGL) {
         V.glClearNamedFramebufferfi(framebuffer, buffer, drawbuffer, depth, stencil);
      } else {
         GL45C.glClearNamedFramebufferfi(framebuffer, buffer, drawbuffer, depth, stencil);
      }
   }

   public static int glCheckNamedFramebufferStatus(int framebuffer, int target) {
      if (VGL) {
         return V.glCheckNamedFramebufferStatus(framebuffer, target);
      } else {
         return GL45C.glCheckNamedFramebufferStatus(framebuffer, target);
      }
   }

   public static void glBlitNamedFramebuffer(int read, int draw, int sx0, int sy0, int sx1, int sy1, int dx0, int dy0, int dx1, int dy1, int mask, int filter) {
      if (VGL) {
         V.glBlitNamedFramebuffer(read, draw, sx0, sy0, sx1, sy1, dx0, dy0, dx1, dy1, mask, filter);
      } else {
         GL45C.glBlitNamedFramebuffer(read, draw, sx0, sy0, sx1, sy1, dx0, dy0, dx1, dy1, mask, filter);
      }
   }

   public static void glDeleteRenderbuffers(int renderbuffer) {
      if (VGL) {
         V.glDeleteRenderbuffers(renderbuffer);
      } else {
         GL30C.glDeleteRenderbuffers(renderbuffer);
      }
   }

   public static void glShaderSource(int shader, CharSequence source) {
      if (VGL) {
         V.glShaderSource(shader, source);
      } else {
         GL20C.glShaderSource(shader, source);
      }
   }

   public static void glLinkProgram(int program) {
      if (VGL) {
         V.glLinkProgram(program);
      } else {
         GL20C.glLinkProgram(program);
      }
   }

   public static int glGetShaderi(int shader, int pname) {
      if (VGL) {
         return V.glGetShaderi(shader, pname);
      } else {
         return GL20C.glGetShaderi(shader, pname);
      }
   }

   public static String glGetShaderInfoLog(int shader) {
      if (VGL) {
         return V.glGetShaderInfoLog(shader);
      } else {
         return GL20C.glGetShaderInfoLog(shader);
      }
   }

   public static int glGetProgrami(int program, int pname) {
      if (VGL) {
         return V.glGetProgrami(program, pname);
      } else {
         return GL20C.glGetProgrami(program, pname);
      }
   }

   public static String glGetProgramInfoLog(int program) {
      if (VGL) {
         return V.glGetProgramInfoLog(program);
      } else {
         return GL20C.glGetProgramInfoLog(program);
      }
   }

   public static int glCreateShader(int type) {
      if (VGL) {
         return V.glCreateShader(type);
      } else {
         return GL20C.glCreateShader(type);
      }
   }

   public static int glCreateProgram() {
      if (VGL) {
         return V.glCreateProgram();
      } else {
         return GL20C.glCreateProgram();
      }
   }

   public static void glCompileShader(int shader) {
      if (VGL) {
         V.glCompileShader(shader);
      } else {
         GL20C.glCompileShader(shader);
      }
   }

   public static void glGetIntegerv(int pname, int[] data) {
      if (VGL) {
         V.glGetIntegerv(pname, data);
      } else {
         GL11C.glGetIntegerv(pname, data);
      }
   }

   public static void glGetBooleanv(int pname, java.nio.ByteBuffer data) {
      if (VGL) {
         V.glGetBooleanv(pname, data);
      } else {
         GL11C.glGetBooleanv(pname, data);
      }
   }

   public static void glBindTexture(int target, int texture) {
      if (VGL) {
         V.glBindTexture(target, texture);
      } else {
         GL11C.glBindTexture(target, texture);
      }
   }

   /** Only loaded when the fork is present. */
   private static final class V {
      static boolean vk() {
         return me.cortex.voxy.client.core.gl.vgl.VGL.VK;
      }

      static int external(com.mojang.renderpearl.api.textures.GpuTextureView view) {
         return me.cortex.voxy.client.core.gl.vgl.VkGL.externalTexture(view);
      }

      static void resume() {
         me.cortex.voxy.client.core.gl.vgl.VkCtx.resumeMcPass();
      }

      static void texSub(int texture, int level, int x, int y, int w, int h, int format, int type, long pixels) {
         me.cortex.voxy.client.core.gl.vgl.VGL.nglTextureSubImage2D(texture, level, x, y, w, h, format, type, pixels);
      }

      static void clearfv(int framebuffer, int buffer, int drawbuffer, long value) {
         me.cortex.voxy.client.core.gl.vgl.VGL.nglClearNamedFramebufferfv(framebuffer, buffer, drawbuffer, value);
      }

      static int glGetUniformLocation(int program, CharSequence name) {
         return me.cortex.voxy.client.core.gl.vgl.VGL.glGetUniformLocation(program, name);
      }

      static int glGetInteger(int pname) {
         return me.cortex.voxy.client.core.gl.vgl.VGL.glGetInteger(pname);
      }

      static void glProgramUniform1f(int program, int location, float v) {
         me.cortex.voxy.client.core.gl.vgl.VGL.glProgramUniform1f(program, location, v);
      }

      static void glProgramUniform1i(int program, int location, int v) {
         me.cortex.voxy.client.core.gl.vgl.VGL.glProgramUniform1i(program, location, v);
      }

      static void glProgramUniform2f(int program, int location, float a, float b) {
         me.cortex.voxy.client.core.gl.vgl.VGL.glProgramUniform2f(program, location, a, b);
      }

      static void glProgramUniform3f(int program, int location, float a, float b, float c) {
         me.cortex.voxy.client.core.gl.vgl.VGL.glProgramUniform3f(program, location, a, b, c);
      }

      static void glTextureParameteri(int texture, int pname, int value) {
         me.cortex.voxy.client.core.gl.vgl.VGL.glTextureParameteri(texture, pname, value);
      }

      static void glBindFramebuffer(int target, int framebuffer) {
         me.cortex.voxy.client.core.gl.vgl.VGL.glBindFramebuffer(target, framebuffer);
      }

      static void glBindTextureUnit(int unit, int texture) {
         me.cortex.voxy.client.core.gl.vgl.VGL.glBindTextureUnit(unit, texture);
      }

      static void glDisable(int cap) {
         me.cortex.voxy.client.core.gl.vgl.VGL.glDisable(cap);
      }

      static void glEnable(int cap) {
         me.cortex.voxy.client.core.gl.vgl.VGL.glEnable(cap);
      }

      static boolean glIsEnabled(int cap) {
         return me.cortex.voxy.client.core.gl.vgl.VGL.glIsEnabled(cap);
      }

      static void glNamedFramebufferTexture(int framebuffer, int attachment, int texture, int level) {
         me.cortex.voxy.client.core.gl.vgl.VGL.glNamedFramebufferTexture(framebuffer, attachment, texture, level);
      }

      static void glUseProgram(int program) {
         me.cortex.voxy.client.core.gl.vgl.VGL.glUseProgram(program);
      }

      static void glActiveTexture(int texture) {
         me.cortex.voxy.client.core.gl.vgl.VGL.glActiveTexture(texture);
      }

      static int glCreateFramebuffers() {
         return me.cortex.voxy.client.core.gl.vgl.VGL.glCreateFramebuffers();
      }

      static void glDrawArrays(int mode, int first, int count) {
         me.cortex.voxy.client.core.gl.vgl.VGL.glDrawArrays(mode, first, count);
      }

      static void glBindSampler(int unit, int sampler) {
         me.cortex.voxy.client.core.gl.vgl.VGL.glBindSampler(unit, sampler);
      }

      static void glUniform2f(int location, float a, float b) {
         me.cortex.voxy.client.core.gl.vgl.VGL.glUniform2f(location, a, b);
      }

      static void glUniform3f(int location, float a, float b, float c) {
         me.cortex.voxy.client.core.gl.vgl.VGL.glUniform3f(location, a, b, c);
      }

      static void glUniform1f(int location, float v) {
         me.cortex.voxy.client.core.gl.vgl.VGL.glUniform1f(location, v);
      }

      static void glUniform1i(int location, int v) {
         me.cortex.voxy.client.core.gl.vgl.VGL.glUniform1i(location, v);
      }

      static void glDeleteTextures(int texture) {
         me.cortex.voxy.client.core.gl.vgl.VGL.glDeleteTextures(texture);
      }

      static void glColorMask(boolean r, boolean g, boolean b, boolean a) {
         me.cortex.voxy.client.core.gl.vgl.VGL.glColorMask(r, g, b, a);
      }

      static void glTextureStorage2D(int texture, int levels, int internalFormat, int width, int height) {
         me.cortex.voxy.client.core.gl.vgl.VGL.glTextureStorage2D(texture, levels, internalFormat, width, height);
      }

      static int glCreateTextures(int target) {
         return me.cortex.voxy.client.core.gl.vgl.VGL.glCreateTextures(target);
      }

      static void glBindVertexArray(int array) {
         me.cortex.voxy.client.core.gl.vgl.VGL.glBindVertexArray(array);
      }

      static void glDeleteShader(int shader) {
         me.cortex.voxy.client.core.gl.vgl.VGL.glDeleteShader(shader);
      }

      static void glAttachShader(int program, int shader) {
         me.cortex.voxy.client.core.gl.vgl.VGL.glAttachShader(program, shader);
      }

      static void glBindBuffer(int target, int buffer) {
         me.cortex.voxy.client.core.gl.vgl.VGL.glBindBuffer(target, buffer);
      }

      static void glViewport(int x, int y, int w, int h) {
         me.cortex.voxy.client.core.gl.vgl.VGL.glViewport(x, y, w, h);
      }

      static void glPixelStorei(int pname, int param) {
         me.cortex.voxy.client.core.gl.vgl.VGL.glPixelStorei(pname, param);
      }

      static void glNamedRenderbufferStorage(int renderbuffer, int internalFormat, int w, int h) {
         me.cortex.voxy.client.core.gl.vgl.VGL.glNamedRenderbufferStorage(renderbuffer, internalFormat, w, h);
      }

      static void glNamedFramebufferRenderbuffer(int framebuffer, int attachment, int target, int renderbuffer) {
         me.cortex.voxy.client.core.gl.vgl.VGL.glNamedFramebufferRenderbuffer(framebuffer, attachment, target, renderbuffer);
      }

      static void glGenerateTextureMipmap(int texture) {
         me.cortex.voxy.client.core.gl.vgl.VGL.glGenerateTextureMipmap(texture);
      }

      static int glCreateVertexArrays() {
         return me.cortex.voxy.client.core.gl.vgl.VGL.glCreateVertexArrays();
      }

      static int glCreateRenderbuffers() {
         return me.cortex.voxy.client.core.gl.vgl.VGL.glCreateRenderbuffers();
      }

      static void glClearNamedFramebufferfi(int framebuffer, int buffer, int drawbuffer, float depth, int stencil) {
         me.cortex.voxy.client.core.gl.vgl.VGL.glClearNamedFramebufferfi(framebuffer, buffer, drawbuffer, depth, stencil);
      }

      static int glCheckNamedFramebufferStatus(int framebuffer, int target) {
         return me.cortex.voxy.client.core.gl.vgl.VGL.glCheckNamedFramebufferStatus(framebuffer, target);
      }

      static void glBlitNamedFramebuffer(int read, int draw, int sx0, int sy0, int sx1, int sy1, int dx0, int dy0, int dx1, int dy1, int mask, int filter) {
         me.cortex.voxy.client.core.gl.vgl.VGL.glBlitNamedFramebuffer(read, draw, sx0, sy0, sx1, sy1, dx0, dy0, dx1, dy1, mask, filter);
      }

      static void glDeleteRenderbuffers(int renderbuffer) {
         me.cortex.voxy.client.core.gl.vgl.VGL.glDeleteRenderbuffers(renderbuffer);
      }

      static void glShaderSource(int shader, CharSequence source) {
         me.cortex.voxy.client.core.gl.vgl.VGL.glShaderSource(shader, source);
      }

      static void glLinkProgram(int program) {
         me.cortex.voxy.client.core.gl.vgl.VGL.glLinkProgram(program);
      }

      static int glGetShaderi(int shader, int pname) {
         return me.cortex.voxy.client.core.gl.vgl.VGL.glGetShaderi(shader, pname);
      }

      static String glGetShaderInfoLog(int shader) {
         return me.cortex.voxy.client.core.gl.vgl.VGL.glGetShaderInfoLog(shader);
      }

      static int glGetProgrami(int program, int pname) {
         return me.cortex.voxy.client.core.gl.vgl.VGL.glGetProgrami(program, pname);
      }

      static String glGetProgramInfoLog(int program) {
         return me.cortex.voxy.client.core.gl.vgl.VGL.glGetProgramInfoLog(program);
      }

      static int glCreateShader(int type) {
         return me.cortex.voxy.client.core.gl.vgl.VGL.glCreateShader(type);
      }

      static int glCreateProgram() {
         return me.cortex.voxy.client.core.gl.vgl.VGL.glCreateProgram();
      }

      static void glCompileShader(int shader) {
         me.cortex.voxy.client.core.gl.vgl.VGL.glCompileShader(shader);
      }

      static void glGetIntegerv(int pname, int[] data) {
         me.cortex.voxy.client.core.gl.vgl.VGL.glGetIntegerv(pname, data);
      }

      static void glGetBooleanv(int pname, java.nio.ByteBuffer data) {
         me.cortex.voxy.client.core.gl.vgl.VGL.glGetBooleanv(pname, data);
      }

      static void glBindTexture(int target, int texture) {
         me.cortex.voxy.client.core.gl.vgl.VGL.glBindTexture(target, texture);
      }

   }
}
