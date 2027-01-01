package com.sheralle.knightsedge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.block.model.BlockModel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraftforge.client.event.RenderHandEvent;
import org.joml.Matrix4f;

import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;

/** Vanilla BLOCK endpoints around the unchanged accepted shield motion; render only. */
final class ShieldEntryPose {
    private static final Map<Player, State> STATES = new WeakHashMap<>();
    private static final Map<Player, Observation> DRAWN = new WeakHashMap<>();
    private static final ResourceLocation BLOCKING_MODEL = new ResourceLocation("minecraft", "item/shield_blocking");
    private static Object world;

    private ShieldEntryPose() { }

    private static void ensureWorld(Minecraft mc) {
        if (world != mc.level) { STATES.clear(); DRAWN.clear(); world = mc.level; }
    }

    private static boolean context(Player player) {
        Minecraft mc = Minecraft.getInstance();
        return player.isAlive() && !player.isSpectator() && !player.isSleeping() && player.level() == world
                && ShieldSpearClientActions.groundPriority(player)
                && ShieldSpearClientActions.compatibleUse(player) && !StanceAuthorityClientActions.active(player)
                && (player != mc.player || mc.screen == null && mc.isWindowActive()
                && player.containerMenu == player.inventoryMenu);
    }

    private static State state(Player player, float partial) {
        Minecraft mc = Minecraft.getInstance();
        ensureWorld(mc);
        if (!context(player)) {
            STATES.remove(player); DRAWN.remove(player); return null;
        }
        double now = player.tickCount + (double) partial;
        var window = window(player, partial);
        State state = STATES.get(player);
        if (state != null && (state.arm != player.getMainArm()
                || state.item != player.getMainHandItem().getItem() || state.off != player.getOffhandItem().getItem()
                || state.slot != player.getInventory().selected || now < state.seen || now - state.seen > 10)) state = null;
        if (window != null && ShieldSpearAnimation.available()) {
            if (state == null || !state.owner.equals(window.owner())) {
                Observation previous = DRAWN.get(player);
                if (previous != null && !previous.valid(player, now)) previous = null;
                state = new State(player, window.owner(), now, previous);
            }
            state.seen = now;
            state.ending = -1;
            state.finishedAt = -1;
            double width = Math.min(SpearPoseTransitions.DURATION, window.duration() * .2);
            double entered = Math.min(window.elapsed(), now - state.entered);
            state.entryWeight = smooth(entered / width);
            state.weight = state.entryWeight * smooth(window.remaining() / width);
            STATES.put(player, state);
            return state;
        }
        if (state == null || SpearThrustClientActions.active(player)
                || PhalanxClientActions.showing(player) || StanceClientActions.hasVisual(player)) {
            STATES.remove(player); return null;
        }
        if (state.ending < 0) state.ending = now;
        // The body rest track may have a later start (e.g. USE ends after the attack).
        // Keep only its parent correction until that track, not this timer, has settled.
        if (state.finishedAt >= 0 && now > state.finishedAt
                || now - state.ending > SpearPoseTransitions.DURATION
                && (state.model == null || now - state.modelAt > 10)) {
            STATES.remove(player); return null;
        }
        state.seen = now;
        return state;
    }

    static boolean active(Player player) {
        return window(player, Minecraft.getInstance().getFrameTime()) != null && ShieldSpearAnimation.available();
    }

    private static SpearThrustClientActions.ShieldWindow window(Player player, float partial) {
        var window = SpearThrustClientActions.shieldWindow(player, partial);
        return window != null ? window : ShieldSpearClientActions.ordinaryWindow(player, partial);
    }

    private static float smooth(double value) {
        float t = (float) Math.max(0, Math.min(1, value));
        return t * t * (3 - 2 * t);
    }

    private static ModelPart[] parts(SuppliedSpearPlayerModel model) {
        return new ModelPart[]{model.head, model.body, model.rightArm, model.leftArm, model.rightLeg, model.leftLeg};
    }

    private static Matrix4f hand(SuppliedSpearPlayerModel model, HumanoidArm arm) {
        PoseStack pose = new PoseStack();
        model.translateToHand(arm, pose); // Includes the actual slim wrist correction, exactly once.
        return new Matrix4f(pose.last().pose());
    }

    static void capture(SuppliedSpearPlayerModel model, Player player, float partial) {
        State state = state(player, partial);
        if (state == null) return;
        state.model = model;
        state.modelAt = player.tickCount + (double) partial;
        state.reference = SpearPoseTransitions.matrices(parts(model));
        state.vanillaMain = hand(model, player.getMainArm());
        state.vanillaOff = hand(model, player.getMainArm().getOpposite());
    }

    static boolean apply(SuppliedSpearPlayerModel model, Player player, float partial) {
        // Active 24-segment Flex shield-thrust owns the 3P body during strike; pure RMB guard uses vanilla BLOCK.
        if (ShieldSpearClientActions.frame(player, partial) != null && GeAttackFlexData.available()
                && !player.isPassenger() && !player.isFallFlying() && !StanceClientActions.hasVisual(player)) {
            return false;
        }
        State state = state(player, partial);
        if (state == null || state.model != model || state.reference == null) return false;
        state.sourceMain = hand(model, player.getMainArm());
        state.sourceOff = hand(model, player.getMainArm().getOpposite());
        if (state.ending >= 0) return false; // Existing dynamic-rest blend owns the post-authority tail.
        Matrix4f[] source = SpearPoseTransitions.matrices(parts(model));
        Matrix4f[] result = new Matrix4f[source.length];
        for (int i = 0; i < source.length; i++) {
            // When already guarding (previousBody == null), PhalanxClientActions already keeps head/body/rightArm/legs
            // aligned with live aim (0° whip). Only blend leftArm (i == 3, the shield arm) against vanilla BLOCK.
            if (state.previousBody == null && i != 3) {
                result[i] = source[i];
                continue;
            }
            result[i] = state.body[i].blend(state.reference[i], source[i], state.weight);
            if (state.previousBody != null)
                result[i] = state.entryBody[i].blend(state.previousBody[i], result[i], state.entryWeight);
        }
        SpearPoseTransitions.applyModel(parts(model), result);
        SpearPoseTransitions.remember(player, "body", result, partial);
        return true;
    }

    static void resolved(Player player, float partial) {
        State state = STATES.get(player);
        double now = player.tickCount + (double) partial;
        if (state != null && state.ending >= 0 && state.modelAt == now
                && now - state.ending >= SpearPoseTransitions.DURATION
                && SpearPoseTransitions.settledThisFrame(player, "body", partial)) state.finishedAt = now;
    }

    /** Called after the actual vanilla player mesh submission, before its item layers. */
    static void observeModel(SuppliedSpearPlayerModel model, Player player, float partial) {
        ensureWorld(Minecraft.getInstance());
        if (!context(player) || StanceClientActions.hasVisual(player) || PhalanxClientActions.showing(player)) {
            DRAWN.remove(player); return;
        }
        double now = player.tickCount + (double) partial;
        boolean guard = ShieldSpearClientActions.usingShield(player)
                && ShieldSpearClientActions.frame(player, partial) == null
                && !SpearThrustClientActions.active(player)
                && !PhalanxClientActions.showing(player)
                && !SpearPoseTransitions.transitioning(player, "body", partial);
        DRAWN.put(player, new Observation(player, now, guard, SpearPoseTransitions.matrices(parts(model)),
                hand(model, player.getMainArm()), hand(model, player.getMainArm().getOpposite())));
    }

    static void observeItem(LivingEntity entity, String channel, Matrix4f matrix, float partial) {
        if (!(entity instanceof Player player) || !channel.startsWith("third-")) return;
        if (!context(player)) { DRAWN.remove(player); return; }
        Observation observation = DRAWN.get(player);
        double now = player.tickCount + (double) partial;
        if (observation == null || observation.time != now || !observation.valid(player, now)) return;
        if (channel.endsWith("-off")) { observation.offItem = new Matrix4f(matrix); observation.offDrawn = true; }
        else { observation.mainItem = new Matrix4f(matrix); observation.mainDrawn = true; }
    }

    /** Normal shield fallback enters the vanilla wrist/display draw immediately after this hook. */
    static void observeVanillaOffhand(LivingEntity entity, float partial) {
        if (!(entity instanceof Player player)) return;
        Observation observation = DRAWN.get(player);
        double now = player.tickCount + (double) partial;
        if (observation == null || observation.time != now || !observation.valid(player, now)) return;
        PoseStack pose = new PoseStack();
        pose.mulPoseMatrix(observation.off);
        pose.mulPose(Axis.XP.rotationDegrees(-90));
        pose.mulPose(Axis.YP.rotationDegrees(180));
        boolean left = player.getMainArm().getOpposite() == HumanoidArm.LEFT;
        pose.translate((left ? -1 : 1) / 16F, .125, -.625);
        var stack = player.getOffhandItem();
        var display = left ? ItemDisplayContext.THIRD_PERSON_LEFT_HAND : ItemDisplayContext.THIRD_PERSON_RIGHT_HAND;
        Minecraft.getInstance().getItemRenderer().getModel(stack, player.level(), player, 0)
                .getTransforms().getTransform(display).apply(left, pose);
        observeItem(player, "third-off", pose.last().pose(), partial);
    }

    static void firstPerson(RenderHandEvent event) {
        Player player = Minecraft.getInstance().player;
        if (player == null) return;
        State state = state(player, event.getPartialTick());
        if (state == null || state.ending >= 0) return;
        state.firstHand = event.getHand();
        state.equip = event.getEquipProgress();
        state.firstAt = player.tickCount + (double) event.getPartialTick();
    }

    static Matrix4f item(LivingEntity entity, String channel, Matrix4f source, float partial) {
        if (!(entity instanceof Player player)) return null;
        State state = state(player, partial);
        if (state == null) return null;
        boolean off = channel.endsWith("-off");
        HumanoidArm arm = off ? player.getMainArm().getOpposite() : player.getMainArm();
        boolean left = arm == HumanoidArm.LEFT;
        var stack = off ? player.getOffhandItem() : player.getMainHandItem();
        double now = player.tickCount + (double) partial;
        boolean first = channel.startsWith("first-");
        // Mainhand spear uses SpearPoseTransitions directly. Once shield slams onto ground (planted),
        // SpearPoseTransitions handles entry/exit so ShieldEntryPose never pops the planted shield back up mid-hold!
        if (!off || ShieldSpearClientActions.frame(player, partial) != null) return null;
        PoseStack reference = new PoseStack();
        ItemDisplayContext context;
        if (first) {
            if (state.ending >= 0 || now != state.firstAt
                    || state.firstHand != (off ? net.minecraft.world.InteractionHand.OFF_HAND
                    : net.minecraft.world.InteractionHand.MAIN_HAND)) return null;
            // ItemInHandRenderer BLOCK uses applyItemArmTransform, with no swing transform.
            reference.translate(left ? -.56F : .56F, -.52F - state.equip * .6F, -.72F);
            context = left ? ItemDisplayContext.FIRST_PERSON_LEFT_HAND : ItemDisplayContext.FIRST_PERSON_RIGHT_HAND;
        } else {
            if (!channel.startsWith("third-") || state.model == null || now != state.modelAt
                    || state.sourceMain == null || state.sourceOff == null) return null;
            reference.mulPoseMatrix(off ? state.vanillaOff : state.vanillaMain);
            reference.mulPose(Axis.XP.rotationDegrees(-90));
            reference.mulPose(Axis.YP.rotationDegrees(180));
            reference.translate((left ? -1 : 1) / 16F, .125, -.625);
            context = left ? ItemDisplayContext.THIRD_PERSON_LEFT_HAND : ItemDisplayContext.THIRD_PERSON_RIGHT_HAND;
        }
        var mc = Minecraft.getInstance();
        var transforms = mc.getItemRenderer().getModel(stack, player.level(), player, 0).getTransforms();
        if (off && state.ending < 0 && stack.is(net.minecraft.world.item.Items.SHIELD)
                && !ShieldSpearClientActions.usingShield(player)) {
            // An authority ACK can beat vanilla USE metadata on remote players. Resolve the
            // already loaded vanilla blocking display reference, without faking item use.
            var bakery = mc.getModelManager().getModelBakery();
            if (bakery != null && bakery.getModel(BLOCKING_MODEL) instanceof BlockModel blocking)
                transforms = blocking.getTransforms();
        }
        transforms.getTransform(context).apply(left, reference);
        ContinuousAffineBlend blend = state.items.computeIfAbsent(channel, key -> new ContinuousAffineBlend());
        if (first) return blend.blend(reference.last().pose(), source, state.weight);
        Matrix4f finalHand = hand(state.model, arm);
        // The vanilla fallback already includes the final arm. Strip that same parent,
        // not the pre-transition source arm, before blending BLOCK/non-blocking item binds.
        boolean fallback = state.ending >= 0 && (off || !PhalanxClientActions.animating(player));
        Matrix4f sourceHand = fallback ? finalHand : off ? state.sourceOff : state.sourceMain;
        Matrix4f vanillaHand = off ? state.vanillaOff : state.vanillaMain;
        Matrix4f bind = new Matrix4f(sourceHand).invert().mul(source);
        if (state.ending < 0) {
            bind = blend.blend(new Matrix4f(vanillaHand).invert()
                    .mul(reference.last().pose()), bind, state.weight);
            Matrix4f previous = state.previousBinds.get(channel);
            if (previous != null) bind = state.entryItems.computeIfAbsent(channel, key -> new ContinuousAffineBlend())
                    .blend(previous, bind, state.entryWeight);
            state.lastBinds.put(channel, new Matrix4f(bind));
        } else {
            Matrix4f from = state.lastBinds.get(channel);
            if (from != null) bind = state.exits.computeIfAbsent(channel, key -> new ContinuousAffineBlend())
                    .blend(from, bind, smooth((now - state.ending) / SpearPoseTransitions.DURATION));
        }
        // Follow the final arm, not a separately interpolated world-space weapon/shoulder.
        return finalHand.mul(bind);
    }

    private static final class Observation {
        final double time;
        final Object item, offType;
        final int slot;
        final HumanoidArm arm;
        final boolean guard;
        final Matrix4f[] body;
        final Matrix4f main, off;
        Matrix4f mainItem, offItem;
        boolean mainDrawn, offDrawn;

        Observation(Player player, double time, boolean guard, Matrix4f[] body, Matrix4f main, Matrix4f off) {
            this.time = time; this.guard = guard; this.body = body; this.main = main; this.off = off;
            item = player.getMainHandItem().getItem(); offType = player.getOffhandItem().getItem();
            slot = player.getInventory().selected; arm = player.getMainArm();
        }

        boolean valid(Player player, double now) {
            return now >= time && now - time <= 10 && item == player.getMainHandItem().getItem()
                    && offType == player.getOffhandItem().getItem() && slot == player.getInventory().selected
                    && arm == player.getMainArm();
        }
    }

    private static final class State {
        final String owner;
        final Object item, off;
        final int slot;
        final HumanoidArm arm;
        final double entered;
        final ContinuousAffineBlend[] body = new ContinuousAffineBlend[6];
        final ContinuousAffineBlend[] entryBody = new ContinuousAffineBlend[6];
        final Matrix4f[] previousBody;
        final Map<String, ContinuousAffineBlend> items = new HashMap<>();
        final Map<String, ContinuousAffineBlend> entryItems = new HashMap<>();
        final Map<String, Matrix4f> previousBinds = new HashMap<>();
        final Map<String, ContinuousAffineBlend> exits = new HashMap<>();
        final Map<String, Matrix4f> lastBinds = new HashMap<>();
        double seen, ending = -1, modelAt = -1, firstAt = -1, finishedAt = -1;
        float weight, entryWeight, equip;
        net.minecraft.world.InteractionHand firstHand;
        SuppliedSpearPlayerModel model;
        Matrix4f[] reference;
        Matrix4f vanillaMain, vanillaOff, sourceMain, sourceOff;
        State(Player player, String owner, double now, Observation previous) {
            this.owner = owner; entered = seen = now;
            item = player.getMainHandItem().getItem(); off = player.getOffhandItem().getItem();
            slot = player.getInventory().selected; arm = player.getMainArm();
            if (previous != null && !previous.guard && previous.mainDrawn && previous.offDrawn) {
                previousBody = new Matrix4f[6];
                for (int i = 0; i < 6; i++) previousBody[i] = new Matrix4f(previous.body[i]);
                previousBinds.put("third-main", new Matrix4f(previous.main).invert().mul(previous.mainItem));
                previousBinds.put("third-off", new Matrix4f(previous.off).invert().mul(previous.offItem));
            } else previousBody = null; // A genuinely raised guard keeps its exact BLOCK entry.
            for (int i = 0; i < body.length; i++) {
                body[i] = new ContinuousAffineBlend(); entryBody[i] = new ContinuousAffineBlend();
            }
        }
    }
}
