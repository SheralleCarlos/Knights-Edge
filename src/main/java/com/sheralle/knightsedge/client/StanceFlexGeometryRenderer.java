package com.sheralle.knightsedge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.sheralle.knightsedge.client.prototype.StanceFlexGeometry;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** Deforms the actual baked cubes, retaining vanilla classic/slim/armor UVs and inflation. */
final class StanceFlexGeometryRenderer {
    private static final Map<ModelPart, StanceFlexGeometry.Mesh> MESHES = new WeakHashMap<>();
    private static final Map<ModelPart, List<StanceFlexGeometry.Vertex[]>> SUBDIVIDED_LIMBS = new WeakHashMap<>();
    // Render-thread scratch state to eliminate per-vertex allocations during flexible limb rendering.
    private static final ThreadLocal<Scratch> SCRATCH = ThreadLocal.withInitial(Scratch::new);

    private static final class Scratch {
        final PoseStack bind = new PoseStack();
        final Matrix4f original = new Matrix4f();
        final Matrix4f headRot = new Matrix4f();
        final Matrix4f partMatrix = new Matrix4f();
        final Matrix4f headRigid = new Matrix4f();
        final Matrix4f bodyRigid = new Matrix4f();
        final org.joml.Quaternionf qOrig = new org.joml.Quaternionf();
        final org.joml.Quaternionf qTgt = new org.joml.Quaternionf();
        final Vector3f tOrig = new Vector3f();
        final Vector3f tTgt = new Vector3f();
        final Vector3f[] points = {new Vector3f(), new Vector3f(), new Vector3f(), new Vector3f()};
        final Vector3f edge1 = new Vector3f();
        final Vector3f edge2 = new Vector3f();
        final Vector3f normal = new Vector3f();
        final Vector3f tmpA = new Vector3f();
        final Vector3f tmpB = new Vector3f();
        final Vector3f tmpC = new Vector3f();
        float armCenter, angle;
        float headOffX, headOffY, headOffZ;
        int sourceLimb;
        boolean mirror;
        float weight;
    }

    private static List<StanceFlexGeometry.Vertex[]> subdivideLimb(ModelPart part) {
        List<StanceFlexGeometry.Vertex[]> out = new ArrayList<>();
        for (StanceFlexGeometry.Vertex[] face : MESHES.computeIfAbsent(part, StanceFlexGeometry::capture).faces()) {
            int nu = Math.abs(face[1].y() - face[0].y()) > 0.01F ? 24 : 1;
            int nv = Math.abs(face[3].y() - face[0].y()) > 0.01F ? 24 : 1;
            for (int i = 0; i < nu; i++) for (int j = 0; j < nv; j++) {
                float u0 = (float) i / nu, u1 = (float) (i + 1) / nu;
                float v0 = (float) j / nv, v1 = (float) (j + 1) / nv;
                out.add(new StanceFlexGeometry.Vertex[]{
                        mix(mix(face[0], face[1], u0), mix(face[3], face[2], u0), v0),
                        mix(mix(face[0], face[1], u1), mix(face[3], face[2], u1), v0),
                        mix(mix(face[0], face[1], u1), mix(face[3], face[2], u1), v1),
                        mix(mix(face[0], face[1], u0), mix(face[3], face[2], u0), v1)
                });
            }
        }
        return List.copyOf(out);
    }
    private StanceFlexGeometryRenderer() { }
    static Matrix4f bodyAttachment(StanceFlexClientActions.Pose pose) {
        return bodyAttachment(pose, new Matrix4f());
    }
    static Matrix4f bodyAttachment(StanceFlexClientActions.Pose pose, ModelPart target) {
        PoseStack stack = new PoseStack();
        target.translateAndRotate(stack);
        return bodyAttachment(pose, stack.last().pose());
    }
    private static Matrix4f bodyAttachment(StanceFlexClientActions.Pose pose, Matrix4f target) {
        return StanceFlexData.blendTransform(target, bodyMatrix(pose), pose.weight());
    }
    static Matrix4f bodySurfaceAttachment(StanceFlexClientActions.Pose pose, ModelPart target) {
        PoseStack stack = new PoseStack();
        target.translateAndRotate(stack);
        // Skin point() fades final vertices linearly. A quaternion-only attachment fade
        // would follow a different surface between the rigid and flexible endpoints.
        return new Matrix4f(stack.last().pose()).lerp(bodyMatrix(pose), pose.weight());
    }
    private static Matrix4f bodyMatrix(StanceFlexClientActions.Pose pose) {
        Matrix4f result = new Matrix4f().translation(0,24,0).scale(-1,-1,1)
                .mul(StanceFlexData.matrix(pose.frame().body())).translate(0,12,0).scale(-1,-1,1);
        if (pose.mirrored()) result = new Matrix4f().scaling(-1,1,1).mul(result).scale(-1,1,1);
        return StanceFlexClientActions.blocks(result);
    }
    static void render(HumanoidModel<?> model, boolean slim, StanceFlexClientActions.Pose frame,
                       PoseStack pose, VertexConsumer out, int light, int overlay, float r, float g, float b, float a) {
        part(model.head, -2, slim, frame, pose, out, light, overlay, r, g, b, a);
        part(model.hat, -2, slim, frame, pose, out, light, overlay, r, g, b, a);
        part(model.body, -1, slim, frame, pose, out, light, overlay, r, g, b, a);
        part(model.rightArm, 0, slim, frame, pose, out, light, overlay, r, g, b, a);
        part(model.leftArm, 1, slim, frame, pose, out, light, overlay, r, g, b, a);
        part(model.rightLeg, 2, slim, frame, pose, out, light, overlay, r, g, b, a);
        part(model.leftLeg, 3, slim, frame, pose, out, light, overlay, r, g, b, a);
        if (model instanceof PlayerModel<?> player) {
            part(player.jacket, -1, slim, frame, pose, out, light, overlay, r, g, b, a);
            part(player.rightSleeve, 0, slim, frame, pose, out, light, overlay, r, g, b, a);
            part(player.leftSleeve, 1, slim, frame, pose, out, light, overlay, r, g, b, a);
            part(player.rightPants, 2, slim, frame, pose, out, light, overlay, r, g, b, a);
            part(player.leftPants, 3, slim, frame, pose, out, light, overlay, r, g, b, a);
        }
    }

    private static void part(ModelPart part, int limb, boolean slim, StanceFlexClientActions.Pose sample,
                             PoseStack pose, VertexConsumer out, int light, int overlay, float r, float g, float b, float a) {
        if (!part.visible || part.skipDraw) return;
        Scratch sc = SCRATCH.get();
        sc.bind.setIdentity();
        part.translateAndRotate(sc.bind);
        sc.original.set(sc.bind.last().pose());
        StanceFlexData.Frame f = sample.frame();
        sc.mirror = sample.mirrored();
        sc.weight = sample.weight();
        sc.sourceLimb = sc.mirror && limb >= 0 ? limb ^ 1 : limb;
        if (limb == -2) {
            sc.headRot.identity().rotationZYX(part.zRot, part.yRot, part.xRot);
            Quaternionf headDelta;
            if (sample.headOverride() != null) {
                float[] ho = sample.headOverride();
                float mirrorYaw = sc.mirror ? -ho[0] : ho[0];
                float mirrorRoll = sc.mirror ? -ho[2] : ho[2];
                headDelta = HeadCoupling.explicitOffset(new float[]{mirrorYaw, ho[1], mirrorRoll});
            } else if (!sample.ge() && !sample.spearThrust() && !sample.shieldUpright()) {
                // Stance II spins the torso 360°: turn the head WITH the body yaw (horizon-level, zero roll leak!).
                sc.bodyRigid.identity().translation(0.0F, 24.0F / 16.0F, 0.0F).scale(-1.0F, -1.0F, 1.0F)
                        .mul(StanceFlexClientActions.blocks(new Matrix4f().set(f.body())))
                        .translate(0.0F, 12.0F / 16.0F, 0.0F).scale(-1.0F, -1.0F, 1.0F);
                if (sc.mirror) sc.bodyRigid.set(new Matrix4f().scaling(-1.0F, 1.0F, 1.0F).mul(sc.bodyRigid).scale(-1.0F, 1.0F, 1.0F));
                float torsoYaw = (float) Math.atan2(sc.bodyRigid.m20(), sc.bodyRigid.m22());
                sc.headRot.identity().rotationY(torsoYaw).rotateX(Math.max(-0.35F, Math.min(0.35F, part.xRot)));
                headDelta = new Quaternionf();
            } else {
                // Keep player gaze strictly locked onto target/crosshair (zero sideways/downward torso leak!).
                headDelta = new Quaternionf();
            }
            if (Math.abs(headDelta.w) < 0.999999F) {
                sc.qTgt.set(headDelta).mul(sc.headRot.getUnnormalizedRotation(sc.qOrig).normalize()).normalize();
                sc.headRot.set(sc.qTgt);
            }
            sc.headOffX = (sc.mirror ? 1 : -1) * f.head()[0];
            sc.headOffY = 24 - f.head()[1];
            sc.headOffZ = f.head()[2];
            sc.headRigid.set(sc.headRot).setTranslation(sc.headOffX / 16.0F, sc.headOffY / 16.0F, sc.headOffZ / 16.0F);
        } else if (limb == -1) {
            sc.partMatrix.set(f.body());
            // Rigid MC-space torso matrix equivalent to: mc(-localX, 12-vy, vz) -> bodyMat -> (-x, 24-y, z)/16.
            // Using quaternion slerp avoids the 15.2% cross-section shrinkage caused by per-vertex linear lerp!
            sc.bodyRigid.identity().translation(0.0F, 24.0F / 16.0F, 0.0F).scale(-1.0F, -1.0F, 1.0F)
                    .mul(StanceFlexClientActions.blocks(new Matrix4f(sc.partMatrix)))
                    .translate(0.0F, 12.0F / 16.0F, 0.0F).scale(-1.0F, -1.0F, 1.0F);
            if (sc.mirror) sc.bodyRigid.set(new Matrix4f().scaling(-1.0F, 1.0F, 1.0F).mul(sc.bodyRigid).scale(-1.0F, 1.0F, 1.0F));
        } else if (limb == 0 || limb == 1) {
            sc.armCenter = (sc.sourceLimb == 0 ? -1 : 1) * (slim ? .5F : 1);
            // Smooth articulated arc-bend (soft-capped to avoid extreme hollow crease pinch on sleeves/armor).
            sc.angle = Math.max(-1.72F, Math.min(1.72F, f.angles()[sc.sourceLimb]));
            sc.partMatrix.set(f.limbs()[sc.sourceLimb]);
        }
        List<StanceFlexGeometry.Vertex[]> faces = limb >= 0
                ? SUBDIVIDED_LIMBS.computeIfAbsent(part, StanceFlexGeometryRenderer::subdivideLimb)
                : MESHES.computeIfAbsent(part, StanceFlexGeometry::capture).faces();
        for (int idx = 0, n = faces.size(); idx < n; idx++) {
            emitQuad(faces.get(idx), limb, sample, pose, out, light, overlay, r, g, b, a, sc);
        }
    }

    private static void emitQuad(StanceFlexGeometry.Vertex[] face,
                                 int limb, StanceFlexClientActions.Pose sample, PoseStack pose,
                                 VertexConsumer out, int light, int overlay,
                                 float r, float g, float b, float a, Scratch sc) {
        Vector3f[] pts = sc.points;
        for (int k = 0; k < 4; k++) {
            pointInto(face[k], limb, sample, sc, pts[k]);
        }
        sc.edge1.set(pts[1]).sub(pts[0]);
        sc.edge2.set(pts[2]).sub(pts[0]);
        sc.normal.set(sc.edge1).cross(sc.edge2);
        if (sc.normal.lengthSquared() < 1.0E-12F) return;
        sc.normal.normalize();
        Matrix4f poseMat = pose.last().pose();
        org.joml.Matrix3f normMat = pose.last().normal();
        float nx = sc.normal.x, ny = sc.normal.y, nz = sc.normal.z;
        for (int k = 0; k < 4; k++) {
            out.vertex(poseMat, pts[k].x, pts[k].y, pts[k].z).color(r, g, b, a)
                    .uv(face[k].u(), face[k].v()).overlayCoords(overlay).uv2(light)
                    .normal(normMat, nx, ny, nz).endVertex();
        }
    }

    private static void pointInto(StanceFlexGeometry.Vertex v, int limb,
                                  StanceFlexClientActions.Pose sample, Scratch sc, Vector3f dest) {
        float vx = v.x(), vy = v.y(), vz = v.z();
        float localX = sc.mirror ? -vx : vx;
        Vector3f target = sc.tmpA;
        if (limb == -2 || limb == -1) {
            Matrix4f rigidTarget = limb == -2 ? sc.headRigid : sc.bodyRigid;
            sc.original.getUnnormalizedRotation(sc.qOrig).normalize();
            rigidTarget.getUnnormalizedRotation(sc.qTgt).normalize();
            sc.qOrig.slerp(sc.qTgt, sc.weight);
            sc.original.getTranslation(sc.tOrig);
            rigidTarget.getTranslation(sc.tTgt);
            sc.tOrig.lerp(sc.tTgt, sc.weight);
            dest.set(vx / 16.0F, vy / 16.0F, vz / 16.0F);
            sc.qOrig.transform(dest).add(sc.tOrig);
            return;
        }
        if (limb < 2) {
            // Continuous 24-strip smooth joint fold matching stance_flex_mesh.json java_arm_bridge.
            StanceFlexClientActions.bendInto(localX - sc.armCenter, vy + 2.0F, vz, sc.angle, sc.tmpC);
            sc.partMatrix.transformPosition(sc.tmpC, target);
            if (sample.aim() != null) sample.aim().transformPosition(target);
            target.set(-target.x, 24 - target.y, target.z);
        } else {
            if (sample.ge() || sample.spearThrust()) GeAttackFlexData.leg(sample.frame(), sc.sourceLimb - 2, localX, vy, vz, target);
            else StanceFlexData.leg(sample.frame(), sc.sourceLimb - 2, localX, vy, vz, target);
            target.set(-target.x, 24 - target.y, target.z);
        }
        if (sc.mirror && limb != -2) target.x = -target.x;
        target.div(16);
        sc.original.transformPosition(sc.tmpB.set(vx / 16, vy / 16, vz / 16));
        dest.set(sc.tmpB).lerp(target, sc.weight);
    }

    private static StanceFlexGeometry.Vertex mix(StanceFlexGeometry.Vertex a, StanceFlexGeometry.Vertex b, float t) {
        return new StanceFlexGeometry.Vertex(a.x() + (b.x() - a.x()) * t, a.y() + (b.y() - a.y()) * t, a.z() + (b.z() - a.z()) * t,
                a.u() + (b.u() - a.u()) * t, a.v() + (b.v() - a.v()) * t, 0, 0, 0);
    }
    static final class Armor extends HumanoidModel<AbstractClientPlayer> {
        private static AbstractClientPlayer renderingPlayer;
        Armor(ModelPart root) { super(root); }
        static void renderFor(AbstractClientPlayer player, Runnable draw) {
            AbstractClientPlayer previous=renderingPlayer;
            renderingPlayer=player;
            try { draw.run(); } finally { renderingPlayer=previous; }
        }
        @Override public void renderToBuffer(PoseStack pose, VertexConsumer out, int light, int overlay, float r,float g,float b,float a) {
            AbstractClientPlayer player = renderingPlayer;
            float partial = net.minecraft.client.Minecraft.getInstance().getFrameTime();
            StanceFlexClientActions.Pose frame = player == null ? null : StanceFlexClientActions.poseThirdPerson(player, partial);
            if (frame == null) super.renderToBuffer(pose,out,light,overlay,r,g,b,a);
            else render(this,false,frame,pose,out,light,overlay,r,g,b,a);
        }
    }
}
