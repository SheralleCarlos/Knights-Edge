package com.sheralle.knightsedge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.sheralle.knightsedge.network.StanceNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.extensions.common.IClientItemExtensions;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/** Cosmetic state only: never writes item NBT, inventory, player pose or server combat state. */
public final class StanceClientActions implements IClientItemExtensions {
    private static final Map<UUID, Visual> VISUALS = new HashMap<>();
    private static long clock;
    private static ClientLevel world;
    private static final HumanoidModel.ArmPose STANCE_POSE = HumanoidModel.ArmPose.create(
            "KNIGHTS_EDGE_STANCE", false, StanceClientActions::poseArm);

    public static void receive(StanceNetwork.Status packet) {
        Minecraft mc = Minecraft.getInstance();
        ensureWorld(mc);
        if (mc.level == null || !mc.level.dimension().location().equals(packet.dimension())) {
            return;
        }
        Player player = mc.level.getPlayerByUUID(packet.playerId());
        if (player == null || player.getId() != packet.entityId()) {
            return;
        }
        Visual old = VISUALS.get(packet.playerId());
        if (old != null && packet.sequence() < old.sequence) {
            return;
        }
        if (packet.revision() > 0) StanceFlexClientActions.receiveAuthority(player, packet);
        else StanceFlexClientActions.receive(player,"stance",packet.sequence(),packet.phase().name());
        if (packet.phase() == StanceNetwork.Phase.TAP || packet.phase() == StanceNetwork.Phase.END) {
            VISUALS.remove(packet.playerId());
            StanceChargeEffects.stop(packet.playerId());
            return;
        }
        boolean transition = old == null || old.sequence != packet.sequence() || old.phase != packet.phase();
        float from = old == null ? 0 : frame(old, 0).weight;
        if (packet.phase() == StanceNetwork.Phase.RELEASE) {
            from = 0.35F + 0.65F * Math.min(1.0F,
                    packet.ticks() / (float) StanceNetwork.fullChargeTicks(packet.level()));
        }
        Visual visual = transition ? new Visual(packet, from) : old;
        visual.ticks = packet.ticks();
        visual.received = clock;
        VISUALS.put(packet.playerId(), visual);
        if (visual.phase != StanceNetwork.Phase.CHARGING) StanceChargeEffects.stop(packet.playerId());
    }

    public static void cancelLocal(UUID player) {
        StanceFlexClientActions.cancel(player);
        StanceChargeEffects.stop(player);
        Visual old = VISUALS.get(player);
        if (old != null) {
            old.fromWeight = frame(old, 0).weight;
            old.phase = StanceNetwork.Phase.CANCEL;
            old.transition = clock;
            old.received = clock;
        }
    }

    public static void clear() {
        VISUALS.clear();
        StanceFlexClientActions.clear();
        StanceChargeEffects.clear();
    }

    public static void discardVisual(UUID player) {
        VISUALS.remove(player);
        StanceChargeEffects.stop(player);
    }

    private static void ensureWorld(Minecraft mc) {
        if (world != mc.level) {
            clear();
            world = mc.level;
        }
    }

    public static void tick() {
        clock++;
        Minecraft mc = Minecraft.getInstance();
        ensureWorld(mc);
        if (mc.level == null) {
            clear();
            return;
        }
        Iterator<Map.Entry<UUID, Visual>> iterator = VISUALS.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<UUID, Visual> entry = iterator.next();
            Visual visual = entry.getValue();
            Player player = mc.level.getPlayerByUUID(entry.getKey());
            int lifetime = visual.phase == StanceNetwork.Phase.RELEASE ? 7
                    : visual.phase == StanceNetwork.Phase.CANCEL ? 4 : 12;
            if (!visible(player) || clock - visual.received > lifetime) {
                iterator.remove();
                continue;
            }
        }
    }

    private static boolean visible(Player player) {
        Minecraft mc = Minecraft.getInstance();
        return player != null && mc.player != null && player.isAlive() && !player.isSpectator()
                && !player.isPassenger() && !player.isSleeping() && ShieldSpearClientActions.compatibleUse(player)
                && StanceNetwork.stanceLevel(player.getMainHandItem()) > 0
                && player.distanceToSqr(mc.player) <= StanceNetwork.VISUAL_RADIUS * StanceNetwork.VISUAL_RADIUS;
    }

    private static Visual visual(LivingEntity entity) {
        if (!(entity instanceof Player player) || !visible(player)) {
            return null;
        }
        return VISUALS.get(entity.getUUID());
    }

    public static boolean hasVisual(LivingEntity entity) {
        return visual(entity) != null;
    }

    static String chargeVfxKey(Player player) {
        Visual state = visual(player);
        return state != null && state.phase == StanceNetwork.Phase.CHARGING
                && clock - state.received <= 12 ? "stance:" + state.sequence : null;
    }

    private static Frame frame(Visual visual, float partial) {
        float age = clock - visual.transition + partial;
        return switch (visual.phase) {
            case PREPARE -> new Frame(0.35F * Mth.clamp((visual.ticks + partial) / StanceNetwork.HOLD_THRESHOLD,
                    0.0F, 1.0F), 0);
            case CHARGING -> new Frame(0.35F + 0.65F * Mth.clamp(
                    (visual.ticks + partial) / StanceNetwork.fullChargeTicks(visual.level), 0.0F, 1.0F), 0);
            case RELEASE -> new Frame(visual.fromWeight * Math.max(0, 1.0F - age / 7.0F),
                    (float) Math.sin(Math.PI * Mth.clamp(age / 5.0F, 0.0F, 1.0F)));
            case CANCEL -> new Frame(visual.fromWeight * Math.max(0, 1.0F - age / 4.0F), 0);
            default -> new Frame(0, 0);
        };
    }

    @Override
    public HumanoidModel.ArmPose getArmPose(LivingEntity entity, InteractionHand hand, ItemStack stack) {
        HumanoidModel.ArmPose phalanx = PhalanxClientActions.armPose(entity, hand);
        if (phalanx != null) return phalanx;
        return hand == InteractionHand.MAIN_HAND && visual(entity) != null ? STANCE_POSE : null;
    }

    private static void poseArm(HumanoidModel<?> model, LivingEntity entity, HumanoidArm arm) {
        Visual visual = visual(entity);
        if (visual == null) {
            return;
        }
        Frame frame = frame(visual, Minecraft.getInstance().getFrameTime());
        ModelPart part = arm == HumanoidArm.RIGHT ? model.rightArm : model.leftArm;
        float side = arm == HumanoidArm.RIGHT ? 1.0F : -1.0F;
        part.xRot = Mth.lerp(frame.weight, part.xRot, -1.15F + model.head.xRot * 0.5F
                + frame.weight * 0.35F - frame.thrust * 0.8F);
        part.yRot = Mth.lerp(frame.weight, part.yRot, model.head.yRot + side * 0.18F);
        part.zRot = Mth.lerp(frame.weight, part.zRot, side * 0.12F);
    }

    @Override
    public boolean applyForgeHandTransform(PoseStack pose, LocalPlayer player, HumanoidArm arm,
                                          ItemStack stack, float partial, float equip, float swing) {
        if (PhalanxClientActions.transform(pose, player, arm, partial, equip)) return true;
        Visual visual = visual(player);
        if (visual == null || arm != player.getMainArm()) {
            return false;
        }
        Frame frame = frame(visual, partial);
        float side = arm == HumanoidArm.RIGHT ? 1.0F : -1.0F;
        // This hook is INSIDE renderArmWithItem's push/pop, unlike RenderHandEvent.
        pose.translate(side * (0.56D - 0.1D * frame.weight), -0.52D - equip * 0.6D + 0.08D * frame.weight,
                -0.72D + 0.25D * frame.weight - 0.65D * frame.thrust);
        pose.mulPose(Axis.XP.rotationDegrees(-14.0F * frame.weight + 20.0F * frame.thrust));
        pose.mulPose(Axis.YP.rotationDegrees(side * 12.0F * frame.weight));
        pose.mulPose(Axis.ZP.rotationDegrees(side * -8.0F * frame.weight));
        return true;
    }

    private record Frame(float weight, float thrust) { }

    private static final class Visual {
        private final long sequence;
        private final int level;
        private StanceNetwork.Phase phase;
        private final Vec3 direction;
        private int ticks;
        private long received = clock;
        private long transition = clock;
        private float fromWeight;

        private Visual(StanceNetwork.Status packet, float fromWeight) {
            sequence = packet.sequence();
            level = packet.level();
            phase = packet.phase();
            direction = packet.direction();
            ticks = packet.ticks();
            this.fromWeight = fromWeight;
        }
    }
}
