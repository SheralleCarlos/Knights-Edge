package com.sheralle.knightsedge.client.prototype;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.logging.LogUtils;
import com.mojang.math.Axis;
import com.sheralle.knightsedge.KnightsEdge;
import com.sheralle.knightsedge.item.SpearItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RegisterClientCommandsEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.common.ToolActions;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLEnvironment;
import org.joml.Vector3f;

/** Local dev-world technology mannequin, never a replacement player renderer. */
@Mod.EventBusSubscriber(modid = KnightsEdge.MOD_ID, value = Dist.CLIENT)
public final class StanceFlexPreview {
    private static final ResourceLocation WHITE_SURFACE = new ResourceLocation("minecraft", "textures/block/white_concrete.png");
    private static Session session;
    // BufferBuilder has native storage but no public close in 1.20.1. Reuse one bounded
    // scratch buffer rather than leaking a new native allocation per preview command.
    private static MultiBufferSource.BufferSource previewBuffers;
    private StanceFlexPreview() { }

    @SubscribeEvent
    public static void commands(RegisterClientCommandsEvent event) {
        if (FMLEnvironment.production) return;
        var root = Commands.literal("ke_stance_flex")
                .then(Commands.literal("off").executes(context -> { stop(); return 1; }));
        for (boolean slim : new boolean[]{false, true}) {
            root.then(Commands.literal(slim ? "slim" : "classic")
                    .executes(context -> start(slim, -1))
                    .then(Commands.literal("charge").executes(context -> start(slim, 60, true)))
                    .then(Commands.argument("degrees", FloatArgumentType.floatArg(0, 110))
                            .executes(context -> start(slim, FloatArgumentType.getFloat(context, "degrees")))));
        }
        event.getDispatcher().register(root);
    }

    private static int start(boolean slim, float degrees) {
        return start(slim, degrees, false);
    }

    private static void stop() {
        if (session != null) session.chargeEffects.clear();
        session = null;
    }

    private static int start(boolean slim, float degrees, boolean charge) {
        Minecraft mc = Minecraft.getInstance();
        stop();
        if (FMLEnvironment.production || !mc.hasSingleplayerServer() || mc.level == null || mc.player == null) return 0;
        if (!(mc.player.getMainHandItem().getItem() instanceof SpearItem)) {
            mc.player.displayClientMessage(Component.literal("Flex preview: hold a spear in the main hand."), false);
            return 0;
        }
        if (previewBuffers == null) previewBuffers = MultiBufferSource.immediate(new BufferBuilder(262144));
        session = new Session(mc, slim, degrees, charge);
        mc.player.displayClientMessage(Component.literal("Stance flex TECHNOLOGY PREVIEW: skin only; armor unsupported. "
                + "Independent mannequin, no gameplay changes. /ke_stance_flex off"), false);
        if (charge) mc.player.displayClientMessage(Component.literal("Charge FX preview: 30 ticks only."), false);
        return 1;
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || session == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (!valid(mc, session)) { stop(); return; }
        if (!mc.isPaused() && session.charge) {
            // World time can be corrected backwards by the integrated server. The
            // cosmetic session advances only on unpaused client END ticks instead.
            session.chargeTicks = Math.min(StanceFlexChargeEffects.CHARGE_TICKS, session.chargeTicks + 1);
            session.chargeEffects.tick(mc, session.anchor.add(0, 1, 0),
                    session.chargeTicks, session.chargeTicks);
        }
    }

    private static boolean valid(Minecraft mc, Session s) {
        return !FMLEnvironment.production && mc.hasSingleplayerServer() && mc.level == s.level
                && mc.player == s.player && s.player.isAlive() && !s.player.isSpectator()
                && mc.isWindowActive() && (mc.screen == null || mc.screen instanceof ChatScreen)
                && s.player.distanceToSqr(s.anchor) < 256
                && s.player.getInventory().selected == s.slot
                && s.player.getMainHandItem().getItem() == s.main.getItem();
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) { stop(); }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (session == null || event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        Minecraft mc = Minecraft.getInstance();
        Session s = session;
        if (!valid(mc, s)) { stop(); return; }
        PoseStack pose = event.getPoseStack();
        pose.pushPose();
        try {
            Vec3 relative = s.anchor.subtract(event.getCamera().getPosition());
            pose.translate(relative.x, relative.y + 1.5, relative.z);
            pose.mulPose(Axis.YP.rotationDegrees(-s.yaw));
            pose.scale(-1, -1, 1);
            double time = s.charge ? s.chargeTicks + event.getPartialTick()
                    : s.level.getGameTime() + event.getPartialTick() - s.startTick;
            float degrees = s.degrees >= 0 ? s.degrees : (float) (45 * (1 - Math.cos(time * Math.PI / 60)));
            s.render(mc, pose, (float) Math.toRadians(degrees), time);
        } catch (RuntimeException failure) {
            stop();
            LogUtils.getLogger().warn("Stance flex isolated preview disabled after render failure", failure);
        } finally {
            pose.popPose();
            // Dedicated buffer: do not flush or replace the world's/entity renderer's buffers.
            try {
                s.buffers.endBatch();
            } catch (RuntimeException failure) {
                stop();
                LogUtils.getLogger().warn("Stance flex preview buffer flush failed", failure);
            }
        }
    }

    private static final class Session {
        final ClientLevel level;
        final AbstractClientPlayer player;
        final Vec3 anchor;
        final float yaw, degrees;
        final int slot;
        final long startTick;
        final boolean slim;
        final boolean charge;
        int chargeTicks;
        final StanceFlexChargeEffects chargeEffects = new StanceFlexChargeEffects();
        final PlayerModel<AbstractClientPlayer> model;
        final ItemStack main, off;
        final ModelPart[] limbs;
        final StanceFlexGeometry.Mesh[] meshes;
        final MultiBufferSource.BufferSource buffers = previewBuffers;

        Session(Minecraft mc, boolean slim, float degrees, boolean charge) {
            level = mc.level;
            player = mc.player;
            this.slim = slim;
            this.charge = charge;
            this.degrees = degrees;
            yaw = player.getYRot();
            double r = Math.toRadians(yaw);
            anchor = player.position().add(-Math.sin(r) * 3, 0, Math.cos(r) * 3);
            slot = player.getInventory().selected;
            startTick = level.getGameTime();
            main = player.getMainHandItem().copy();
            off = player.getOffhandItem().canPerformAction(ToolActions.SHIELD_BLOCK)
                    ? player.getOffhandItem().copy() : ItemStack.EMPTY;
            model = new PlayerModel<>(mc.getEntityModels().bakeLayer(slim ? ModelLayers.PLAYER_SLIM : ModelLayers.PLAYER), slim);
            limbs = new ModelPart[]{model.rightArm, model.leftArm, model.rightLeg, model.leftLeg,
                    model.rightSleeve, model.leftSleeve, model.rightPants, model.leftPants};
            meshes = new StanceFlexGeometry.Mesh[limbs.length];
            for (int i = 0; i < limbs.length; i++) meshes[i] = StanceFlexGeometry.capture(limbs[i]);
        }

        void render(Minecraft mc, PoseStack pose, float angle, double elapsed) {
            int light = LevelRenderer.getLightColor(level, BlockPos.containing(anchor.add(0, 1, 0)));
            VertexConsumer skin = buffers.getBuffer(RenderType.entityTranslucent(player.getSkinTextureLocation()));
            surface(pose, skin, light, angle);
            if (charge && elapsed >= 0 && elapsed < StanceFlexChargeEffects.CHARGE_TICKS) {
                float envelope = (float) Math.min(1, Math.min(elapsed / 4,
                        (StanceFlexChargeEffects.CHARGE_TICKS - elapsed) / 4));
                VertexConsumer glow = StanceFlexChargeEffects.surface(
                        buffers.getBuffer(RenderType.entityTranslucentEmissive(WHITE_SURFACE)), 0.22F * envelope);
                surface(pose, glow, light, angle);
            }
            boolean mainLeft = player.getMainArm() == HumanoidArm.LEFT;
            held(mc, pose, light, main, mainLeft, -angle);
            held(mc, pose, light, off, !mainLeft, -angle);
        }

        void surface(PoseStack pose, VertexConsumer skin, int light, float angle) {
            model.head.render(pose, skin, light, OverlayTexture.NO_OVERLAY);
            model.body.render(pose, skin, light, OverlayTexture.NO_OVERLAY);
            if (player.isModelPartShown(PlayerModelPart.HAT)) model.hat.render(pose, skin, light, OverlayTexture.NO_OVERLAY);
            if (player.isModelPartShown(PlayerModelPart.JACKET)) model.jacket.render(pose, skin, light, OverlayTexture.NO_OVERLAY);
            for (int i = 0; i < limbs.length; i++) {
                if (i >= 4 && !outerVisible(i)) continue;
                boolean arm = i % 4 < 2;
                pose.pushPose();
                try {
                    limbs[i].translateAndRotate(pose);
                    // Opposite bend signs expose elbows in front and knees behind. Roots stay fixed.
                    meshes[i].render(pose, skin, light, arm ? 2 : 0, arm ? -angle : angle);
                } finally { pose.popPose(); }
            }
        }

        boolean outerVisible(int index) {
            return player.isModelPartShown(switch (index) {
                case 4 -> PlayerModelPart.RIGHT_SLEEVE;
                case 5 -> PlayerModelPart.LEFT_SLEEVE;
                case 6 -> PlayerModelPart.RIGHT_PANTS_LEG;
                default -> PlayerModelPart.LEFT_PANTS_LEG;
            });
        }

        void held(Minecraft mc, PoseStack pose, int light, ItemStack stack, boolean left, float angle) {
            if (stack.isEmpty()) return;
            pose.pushPose();
            try {
                (left ? model.leftArm : model.rightArm).translateAndRotate(pose);
                float gripX = (left ? 1 : -1) * (slim ? 0.5F : 1);
                Vector3f grip = StanceFlexGeometry.position(gripX, 10, 0, 2, angle);
                pose.translate(grip.x / 16, grip.y / 16, grip.z / 16);
                pose.mulPose(Axis.XP.rotation(angle));
                pose.mulPose(Axis.XP.rotationDegrees(-90));
                pose.mulPose(Axis.YP.rotationDegrees(180));
                mc.getItemRenderer().renderStatic(player, stack,
                        left ? ItemDisplayContext.THIRD_PERSON_LEFT_HAND : ItemDisplayContext.THIRD_PERSON_RIGHT_HAND,
                        left, pose, buffers, level, light, OverlayTexture.NO_OVERLAY, 0);
            } finally { pose.popPose(); }
        }
    }
}
