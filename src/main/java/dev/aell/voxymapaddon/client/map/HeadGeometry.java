package dev.aell.voxymapaddon.client.map;

import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.ModelPart.Polygon;
import net.minecraft.client.model.geom.ModelPart.Vertex;
import org.joml.Vector3f;

final class HeadGeometry {
   private static final String HEAD = "head";
   private static final List<String> FACE_EXTRAS = List.of("hat", "beak", "red_thing", "nose", "snout", "jaw", "mouth", "horns", "left_horn", "right_horn");
   private static final float FRONT_NORMAL = -0.5F;

   private HeadGeometry() {
   }

   // $VF: Could not verify finally blocks. A semaphore variable has been added to preserve control flow.
   // Please report this to the Vineflower issue tracker, at https://github.com/Vineflower/vineflower/issues with a copy of the class file (if you have the rights to distribute it!)
   static List<HeadIconComposer.Quad> capture(Model<?> model) {
      ModelPart root = model.root();
      if (!root.hasChild("head")) {
         return List.of();
      } else {
         ModelPart head = root.getChild("head");
         Set<ModelPart> headParts = Collections.newSetFromMap(new IdentityHashMap<>());
         headParts.addAll(head.getAllParts());
         List<ModelPart> parts = new ArrayList<>();
         parts.add(head);

         for (String name : FACE_EXTRAS) {
            if (root.hasChild(name)) {
               ModelPart extra = root.getChild(name);
               if (!headParts.contains(extra)) {
                  parts.add(extra);
               }
            }
         }

         List<HeadGeometry.RawVertex[]> faces = new ArrayList<>();
         int[] mainIndex = new int[]{-1};
         float[] mainArea = new float[]{0.0F};

         for (ModelPart part : parts) {
            List<ModelPart> all = part.getAllParts();
            List<PartPose> saved = new ArrayList<>(all.size());

            for (ModelPart child : all) {
               saved.add(child.storePose());
               child.resetPose();
            }

            boolean var17 = false /* VF: Semaphore variable */;

            try {
               var17 = true;
               boolean isHead = part == head;
               part.visit(
                  new PoseStack(),
                  (pose, path, index, cube) -> {
                     for (Polygon polygon : cube.polygons) {
                        Vector3f normal = pose.transformNormal(polygon.normal(), new Vector3f());
                        if (!(normal.z() > -0.5F) && polygon.vertices().length >= 4) {
                           Vertex[] vertices = polygon.vertices();
                           HeadGeometry.RawVertex[] face = new HeadGeometry.RawVertex[vertices.length];

                           for (int ix = 0; ix < vertices.length; ix++) {
                              Vector3f position = pose.pose()
                                 .transformPosition(vertices[ix].worldX(), vertices[ix].worldY(), vertices[ix].worldZ(), new Vector3f());
                              face[ix] = new HeadGeometry.RawVertex(position.x(), position.y(), position.z(), vertices[ix].u(), vertices[ix].v());
                           }

                           float area = area(face);
                           if (isHead && path.isEmpty() && area > mainArea[0]) {
                              mainArea[0] = area;
                              mainIndex[0] = faces.size();
                           }

                           faces.add(face);
                        }
                     }
                  }
               );
               var17 = false;
            } finally {
               if (var17) {
                  for (int i = 0; i < all.size(); i++) {
                     all.get(i).loadPose(saved.get(i));
                  }
               }
            }

            for (int i = 0; i < all.size(); i++) {
               all.get(i).loadPose(saved.get(i));
            }
         }

         return toQuads(faces, mainIndex[0]);
      }
   }

   static List<HeadIconComposer.Quad> toQuads(List<HeadGeometry.RawVertex[]> faces, int mainIndex) {
      if (mainIndex >= 0 && mainIndex < faces.size()) {
         HeadGeometry.RawVertex[] main = faces.get(mainIndex);
         double[] gradient = textureGradient(main);
         boolean flipX = gradient[0] < 0.0;
         boolean flipY = gradient[1] < 0.0;
         List<HeadIconComposer.Quad> quads = new ArrayList<>(faces.size());
         quads.add(quad(main, flipX, flipY));

         for (int i = 0; i < faces.size(); i++) {
            if (i != mainIndex) {
               quads.add(quad(faces.get(i), flipX, flipY));
            }
         }

         return quads;
      } else {
         return List.of();
      }
   }

   static double[] textureGradient(HeadGeometry.RawVertex[] face) {
      double e1x = face[1].x() - face[0].x();
      double e1y = face[1].y() - face[0].y();
      double e2x = face[3].x() - face[0].x();
      double e2y = face[3].y() - face[0].y();
      double determinant = e1x * e2y - e1y * e2x;
      if (Math.abs(determinant) < 1.0E-12) {
         return new double[]{1.0, 1.0};
      } else {
         double du1 = face[1].u() - face[0].u();
         double du2 = face[3].u() - face[0].u();
         double dv1 = face[1].v() - face[0].v();
         double dv2 = face[3].v() - face[0].v();
         double uPerX = (du1 * e2y - du2 * e1y) / determinant;
         double vPerY = (dv2 * e1x - dv1 * e2x) / determinant;
         return new double[]{uPerX, vPerY};
      }
   }

   private static HeadIconComposer.Quad quad(HeadGeometry.RawVertex[] face, boolean flipX, boolean flipY) {
      float[] xs = new float[4];
      float[] ys = new float[4];
      float[] us = new float[4];
      float[] vs = new float[4];
      float depth = 0.0F;

      for (int i = 0; i < 4; i++) {
         HeadGeometry.RawVertex vertex = face[i];
         xs[i] = flipX ? -vertex.x() : vertex.x();
         ys[i] = flipY ? -vertex.y() : vertex.y();
         us[i] = vertex.u();
         vs[i] = vertex.v();
         depth += vertex.z();
      }

      return new HeadIconComposer.Quad(xs, ys, us, vs, depth / 4.0F);
   }

   private static float area(HeadGeometry.RawVertex[] face) {
      float minX = Float.POSITIVE_INFINITY;
      float maxX = Float.NEGATIVE_INFINITY;
      float minY = Float.POSITIVE_INFINITY;
      float maxY = Float.NEGATIVE_INFINITY;

      for (HeadGeometry.RawVertex vertex : face) {
         minX = Math.min(minX, vertex.x());
         maxX = Math.max(maxX, vertex.x());
         minY = Math.min(minY, vertex.y());
         maxY = Math.max(maxY, vertex.y());
      }

      return (maxX - minX) * (maxY - minY);
   }

   record RawVertex(float x, float y, float z, float u, float v) {
   }
}
