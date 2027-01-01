package com.sheralle.knightsedge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.sheralle.knightsedge.item.SpearItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;

/** Render-only handoffs. Targets are evaluated each frame; no action lifetime is extended. */
final class SpearPoseTransitions {
    static final float DURATION = 6;
    private static final Map<LivingEntity, Actor> ACTORS = new WeakHashMap<>();
    private static Object world;

    private SpearPoseTransitions() { }

    /** Pair world-hand reflection with the centered item bind basis, keeping the mesh right-handed. */
    static void restoreItemBasis(PoseStack pose, boolean mirrored, float originX) {
        if (!mirrored) return;
        pose.translate(originX, 0, 0);
        pose.scale(-1, 1, 1);
        pose.translate(-originX, 0, 0);
    }

    static Matrix4f restoreItemBasis(Matrix4f pose, boolean mirrored, float originX) {
        return mirrored ? pose.translate(originX, 0, 0).scale(-1, 1, 1).translate(-originX, 0, 0) : pose;
    }

    private static Actor actor(LivingEntity entity) {
        Minecraft mc = Minecraft.getInstance();
        if (world != mc.level) { ACTORS.clear(); world = mc.level; }
        if (!(entity instanceof Player player) || !player.isAlive() || player.isSpectator()
                || player.isSleeping() || player.level() != world
                || !(player.getMainHandItem().getItem() instanceof SpearItem)
                || !ShieldSpearClientActions.compatibleUse(player)
                || player == mc.player && (mc.screen != null || !mc.isWindowActive()
                || player.containerMenu != player.inventoryMenu)) {
            ACTORS.remove(entity);
            return null;
        }
        Actor state = ACTORS.get(entity);
        Object item = player.getMainHandItem().getItem();
        if (state == null || state.item != item || state.offItem != player.getOffhandItem().getItem()
                || state.slot != player.getInventory().selected
                || state.arm != player.getMainArm()) {
            state = new Actor(item, player.getOffhandItem().getItem(), player.getInventory().selected, player.getMainArm());
            ACTORS.put(entity, state);
        }
        return state;
    }

    private static final class Scratch {
        final Vector3f pos = new Vector3f(), scale = new Vector3f();
        final Quaternionf rot = new Quaternionf();
        final Matrix4f local = new Matrix4f(), inv = new Matrix4f();
        final Matrix3f normal = new Matrix3f();
        final Matrix4f[] single = new Matrix4f[]{new Matrix4f()};
    }
    private static final ThreadLocal<Scratch> SCRATCH = ThreadLocal.withInitial(Scratch::new);
    private static Matrix4f[] ensure(Matrix4f[] buf, int len) {
        if (buf == null || buf.length != len) {
            buf = new Matrix4f[len];
            for (int i = 0; i < len; i++) buf[i] = new Matrix4f();
        }
        return buf;
    }
    private static Matrix4f[] copyInto(Matrix4f[] src, Matrix4f[] dst) {
        dst = ensure(dst, src.length);
        for (int i = 0; i < src.length; i++) dst[i].set(src[i]);
        return dst;
    }
    static Matrix4f[] resolve(LivingEntity entity, String channel, Matrix4f[] target, float partial) {
        Actor actor = actor(entity);
        if (actor == null) return target;
        String owner = PhalanxClientActions.renderOwner(entity, partial);
        double now = entity.tickCount + (double) partial;
        Track track = actor.tracks.get(channel);
        if (track == null || now < track.time || now - track.time > 10 || track.last.length != target.length) {
            actor.tracks.put(channel, new Track(owner, now, copy(target)));
            return target;
        }
        if (!owner.equals(track.owner)) {
            track.idleSeed = false;
            track.from = copyInto(track.last, track.from);
            track.blends = new ContinuousAffineBlend[target.length];
            for (int i = 0; i < target.length; i++) track.blends[i] = new ContinuousAffineBlend();
            track.begin = now;
            track.owner = owner;
        }
        float t = Math.max(0, Math.min(1, (float) (now - track.begin) / DURATION));
        t = t * t * (3 - 2 * t);
        Matrix4f[] result = copyInto(target, track.result);
        track.result = result;
        if (track.from != null && t < 1) {
            for (int i = 0; i < result.length; i++)
                result[i].set(track.blends[i].blend(track.from[i], target[i], t));
        } else track.from = null;
        track.last = copyInto(result, track.last);
        track.time = now;
        return result;
    }

    static void forget(LivingEntity entity, String channel) {
        Actor actor = actor(entity);
        if (actor != null) actor.tracks.remove(channel);
    }

    static void retireSettled(LivingEntity entity, String channel) {
        Actor actor = actor(entity);
        Track track = actor == null ? null : actor.tracks.get(channel);
        if (track != null && track.from == null) actor.tracks.remove(channel);
    }

    static boolean hasHistory(LivingEntity entity, String channel) {
        Actor actor = actor(entity);
        Track track = actor == null ? null : actor.tracks.get(channel);
        return track != null && !track.idleSeed && entity.tickCount - track.time <= 10;
    }

    static boolean settledThisFrame(LivingEntity entity, String channel, float partial) {
        Actor actor = ACTORS.get(entity);
        Track track = actor == null ? null : actor.tracks.get(channel);
        return track != null && track.from == null && track.time == entity.tickCount + (double) partial
                && track.owner.equals(PhalanxClientActions.renderOwner(entity, partial));
    }

    static boolean transitioning(LivingEntity entity, String channel, float partial) {
        Actor actor = ACTORS.get(entity);
        Track track = actor == null ? null : actor.tracks.get(channel);
        return track != null && track.from != null && track.time == entity.tickCount + (double) partial;
    }

    static void model(LivingEntity entity, ModelPart[] parts, float partial) {
        Actor actor = actor(entity);
        if (actor == null) return;
        Track existing = actor.tracks.get("body");
        Matrix4f[] buf = existing != null && existing.last.length == parts.length ? ensure(existing.targetBuf, parts.length) : new Matrix4f[parts.length];
        if (existing != null && existing.last.length == parts.length) existing.targetBuf = buf;
        matricesInto(parts, buf);
        Matrix4f[] result = resolve(entity, "body", buf, partial);
        applyModel(parts, result);
    }

    static void matricesInto(ModelPart[] parts, Matrix4f[] target) {
        for (int i = 0; i < parts.length; i++) {
            ModelPart p = parts[i];
            if (target[i] == null) target[i] = new Matrix4f();
            target[i].identity().translation(p.x, p.y, p.z)
                    .rotateZYX(p.zRot, p.yRot, p.xRot).scale(p.xScale, p.yScale, p.zScale);
        }
    }

    static Matrix4f[] matrices(ModelPart[] parts) {
        Matrix4f[] target = new Matrix4f[parts.length];
        for (int i = 0; i < parts.length; i++) {
            ModelPart p = parts[i];
            target[i] = new Matrix4f().translation(p.x, p.y, p.z)
                    .rotateZYX(p.zRot, p.yRot, p.xRot).scale(p.xScale, p.yScale, p.zScale);
        }
        return target;
    }

    static void remember(LivingEntity entity, String channel, Matrix4f[] target, float partial) {
        Actor actor = actor(entity);
        if (actor != null) actor.tracks.put(channel, new Track(PhalanxClientActions.renderOwner(entity, partial),
                entity.tickCount + (double) partial, copy(target)));
    }

    /** Silently records a vanilla idle matrix without hijacking idle rendering; blended on first attack frame. */
    static void seedIdle(LivingEntity entity, String channel, Matrix4f[] target, float partial) {
        Actor actor = actor(entity);
        if (actor == null) return;
        Track seed = new Track(PhalanxClientActions.renderOwner(entity, partial),
                entity.tickCount + (double) partial, copy(target));
        seed.idleSeed = true;
        actor.tracks.put(channel, seed);
    }

    static void applyModel(ModelPart[] parts, Matrix4f[] result) {
        if (result.length != parts.length) return;
        Scratch sc = SCRATCH.get();
        for (int i = 0; i < parts.length; i++) {
            ModelPart p = parts[i];
            result[i].getTranslation(sc.pos);
            result[i].getScale(sc.scale);
            p.setPos(sc.pos.x, sc.pos.y, sc.pos.z);
            // Head look remains live; only the neck position follows the handoff.
            if (i != 0) PhalanxClientActions.setArm(p, result[i].getUnnormalizedRotation(sc.rot));
            p.xScale = sc.scale.x; p.yScale = sc.scale.y; p.zScale = sc.scale.z;
        }
    }

    static void item(LivingEntity entity, String channel, PoseStack pose, Matrix4f base,
                     Matrix3f baseNormal, float partial) {
        Scratch sc = SCRATCH.get();
        Matrix4f local = sc.inv.set(base).invert().mul(pose.last().pose(), sc.local);
        Matrix4f adjusted = ShieldEntryPose.item(entity, channel, local, partial);
        Matrix4f result;
        if (adjusted != null) {
            sc.single[0].set(adjusted);
            remember(entity, channel, sc.single, partial);
            result = adjusted;
        } else {
            sc.single[0].set(local);
            result = resolve(entity, channel, sc.single, partial)[0];
        }
        ShieldEntryPose.observeItem(entity, channel, result, partial);
        pose.last().pose().set(base).mul(result);
        Matrix3f normal = sc.normal.set(result);
        // A handedness-changing linear affine can be singular at its midpoint.
        // Keep normals finite; the actual mirrored geometry still requires visual QA.
        if (Math.abs(normal.determinant()) > 1.0E-6F) normal.invert().transpose();
        else normal.set(local).invert().transpose();
        pose.last().normal().set(baseNormal).mul(normal);
    }

    static boolean firstPersonFallback(net.minecraftforge.client.event.RenderHandEvent event) {
        var mc = Minecraft.getInstance();
        var player = mc.player;
        if (player == null) return false;
        if (!SpearOrdinaryAnimation.available() || StanceClientActions.hasVisual(player)) return false;
        boolean off = event.getHand() == net.minecraft.world.InteractionHand.OFF_HAND;
        String channel = off ? "first-off" : "first-main";
        if (!hasHistory(player, channel)) {
            // Silently record vanilla 1P carry as an idleSeed (NEVER hijack idle rendering -> zero strobe!).
            // When mounted/elytra attack starts, resolve() blends smoothly from this exact vanilla matrix.
            if (!off && player.getMainHandItem().getItem() instanceof SpearItem
                    && (player.isPassenger() || player.isFallFlying())) {
                var stack0 = player.getMainHandItem();
                if (!stack0.isEmpty()) {
                    boolean l0 = player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT;
                    int s0 = l0 ? -1 : 1;
                    PoseStack snap = new PoseStack();
                    snap.translate(s0 * 0.56F, -0.52F - event.getEquipProgress() * 0.6F, -0.72F);
                    var ctx0 = l0 ? net.minecraft.world.item.ItemDisplayContext.FIRST_PERSON_LEFT_HAND
                            : net.minecraft.world.item.ItemDisplayContext.FIRST_PERSON_RIGHT_HAND;
                    mc.getItemRenderer().getModel(stack0, player.level(), player, 0)
                            .getTransforms().getTransform(ctx0).apply(l0, snap);
                    Actor st0 = actor(player);
                    if (st0 != null) {
                        Track seed = new Track(PhalanxClientActions.renderOwner(player, event.getPartialTick()),
                                player.tickCount + (double) event.getPartialTick(),
                                new Matrix4f[]{new Matrix4f(snap.last().pose())});
                        seed.idleSeed = true;
                        st0.tracks.put(channel, seed);
                    }
                }
            }
            return false;
        }
        var stack = off ? player.getOffhandItem() : player.getMainHandItem();
        if (stack.isEmpty() || off && !ShieldSpearClientActions.shield(stack)) {
            forget(player, channel);
            return false;
        }
        boolean left = (player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT) != off;
        int sign = left ? -1 : 1;
        PoseStack pose = event.getPoseStack();
        Matrix4f base = new Matrix4f(pose.last().pose());
        Matrix3f normal = new Matrix3f(pose.last().normal());
        pose.pushPose();
        try {
            boolean using = player.isUsingItem() && player.getUsedItemHand() == event.getHand();
            float swing = event.getSwingProgress();
            float root = net.minecraft.util.Mth.sqrt(swing);
            float sine = net.minecraft.util.Mth.sin(root * (float) Math.PI);
            // Mapped ItemInHandRenderer: ordinary swing versus NONE/BLOCK use branch.
            if (!using) pose.translate(sign * -0.4F * sine,
                    0.2F * net.minecraft.util.Mth.sin(root * 2 * (float) Math.PI),
                    -0.2F * net.minecraft.util.Mth.sin(swing * (float) Math.PI));
            pose.translate(sign * 0.56F, -0.52F - event.getEquipProgress() * 0.6F, -0.72F);
            if (!using) {
                pose.mulPose(com.mojang.math.Axis.YP.rotationDegrees(sign * (45 - 20
                        * net.minecraft.util.Mth.sin(swing * swing * (float) Math.PI))));
                pose.mulPose(com.mojang.math.Axis.ZP.rotationDegrees(sign * -20 * sine));
                pose.mulPose(com.mojang.math.Axis.XP.rotationDegrees(-80 * sine));
                pose.mulPose(com.mojang.math.Axis.YP.rotationDegrees(sign * -45));
            }
            var context = left ? net.minecraft.world.item.ItemDisplayContext.FIRST_PERSON_LEFT_HAND
                    : net.minecraft.world.item.ItemDisplayContext.FIRST_PERSON_RIGHT_HAND;
            mc.getItemRenderer().getModel(stack, player.level(), player, 0)
                    .getTransforms().getTransform(context).apply(left, pose);
            item(player, channel, pose, base, normal, event.getPartialTick());
            event.setCanceled(true);
            mc.getEntityRenderDispatcher().getItemInHandRenderer().renderItem(player, stack,
                    net.minecraft.world.item.ItemDisplayContext.NONE, false, pose,
                    event.getMultiBufferSource(), event.getPackedLight());
        } finally { pose.popPose(); }
        retireSettled(player, channel);
        return true;
    }

    // Read-only QA entry: actual rendered matrices, not authored endpoint predictions.
    static Matrix4f[] snapshot(LivingEntity entity, String channel) {
        Actor actor = ACTORS.get(entity);
        Track track = actor == null ? null : actor.tracks.get(channel);
        return track == null ? new Matrix4f[0] : copy(track.last);
    }

    private static Matrix4f[] copy(Matrix4f[] values) {
        Matrix4f[] result = new Matrix4f[values.length];
        for (int i = 0; i < values.length; i++) result[i] = new Matrix4f(values[i]);
        return result;
    }

    private record Actor(Object item, Object offItem, int slot, Object arm, Map<String, Track> tracks) {
        Actor(Object item, Object offItem, int slot, Object arm) { this(item, offItem, slot, arm, new HashMap<>()); }
    }

    private static final class Track {
        String owner;
        double begin, time;
        boolean idleSeed;
        Matrix4f[] from, last, result, targetBuf;
        ContinuousAffineBlend[] blends;
        Track(String owner, double now, Matrix4f[] last) {
            this.owner = owner; this.begin = now; this.time = now; this.last = last;
        }
    }
}
