package com.sheralle.knightsedge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.logging.LogUtils;
import com.sheralle.knightsedge.KnightsEdge;
import com.sheralle.knightsedge.event.SpearOffhandPriorityEvents;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.layers.PlayerItemInHandLayer;
import net.minecraft.client.renderer.entity.layers.ElytraLayer;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;

import java.util.List;

/** Filter a draw call, not an inventory stack. Leave third-party replacement layers alone. */
@Mod.EventBusSubscriber(modid = KnightsEdge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class PhalanxItemLayers {
    private PhalanxItemLayers() { }

    @SubscribeEvent
    public static void onAddLayers(EntityRenderersEvent.AddLayers event) {
        for (String skin : event.getSkins()) {
            if (!skin.equals("default") && !skin.equals("slim")) continue;
            if (!(event.getPlayerSkin(skin) instanceof PlayerRenderer renderer)) continue;
            try {
                boolean slim = skin.equals("slim");
                if (renderer.getModel().getClass() != PlayerModel.class
                        && !(renderer.getModel() instanceof SuppliedSpearPlayerModel)) {
                    LogUtils.getLogger().warn("Leaving custom player model unchanged for skin {}", skin);
                    continue;
                }
                if (!(renderer.getModel() instanceof SuppliedSpearPlayerModel)) {
                    SuppliedSpearPlayerModel model = new SuppliedSpearPlayerModel(
                            event.getContext().bakeLayer(slim ? ModelLayers.PLAYER_SLIM : ModelLayers.PLAYER), slim);
                    ObfuscationReflectionHelper.setPrivateValue(LivingEntityRenderer.class, renderer, model, "f_115290_");
                }
                // Local official mapping: f_115291_ = LivingEntityRenderer.layers (protected).
                List<RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>>> layers =
                        ObfuscationReflectionHelper.getPrivateValue(LivingEntityRenderer.class, renderer, "f_115291_");
                if (layers == null) continue;
                for (int i = 0; i < layers.size(); i++) {
                    if (layers.get(i).getClass() == PlayerItemInHandLayer.class) {
                        layers.set(i, new MainHandLayer(renderer, event.getContext().getItemInHandRenderer(),
                                layers.get(i)));
                    } else if (layers.get(i).getClass() == ElytraLayer.class) {
                        layers.set(i, new BoundElytraLayer(renderer, layers.get(i)));
                    } else if (layers.get(i).getClass() == net.minecraft.client.renderer.entity.layers.CapeLayer.class
                            || layers.get(i).getClass() == net.minecraft.client.renderer.entity.layers.ParrotOnShoulderLayer.class) {
                        layers.set(i, new FlexAttachmentLayer(renderer, layers.get(i), false));
                    } else if (layers.get(i).getClass() == net.minecraft.client.renderer.entity.layers.CustomHeadLayer.class) {
                        layers.set(i, new FlexAttachmentLayer(renderer, layers.get(i), true));
                    } else if (layers.get(i).getClass() == HumanoidArmorLayer.class) {
                        layers.set(i, new FlexArmorLayer(renderer, layers.get(i), new HumanoidArmorLayer<>(renderer,
                                new StanceFlexGeometryRenderer.Armor(event.getContext().bakeLayer(slim ? ModelLayers.PLAYER_SLIM_INNER_ARMOR : ModelLayers.PLAYER_INNER_ARMOR)),
                                new StanceFlexGeometryRenderer.Armor(event.getContext().bakeLayer(slim ? ModelLayers.PLAYER_SLIM_OUTER_ARMOR : ModelLayers.PLAYER_OUTER_ARMOR)),
                                event.getContext().getModelManager())));
                    }
                }
            } catch (RuntimeException exception) {
                LogUtils.getLogger().warn("Supplied spear player model/item layer integration unavailable for skin {}", skin, exception);
            }
        }
    }

    private static final class FlexArmorLayer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
        private final RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> original;
        private final RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> flex;

        private FlexArmorLayer(PlayerRenderer renderer,
                               RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> original,
                               RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> flex) {
            super(renderer);
            this.original = original;
            this.flex = flex;
        }

        @Override
        public void render(PoseStack pose, MultiBufferSource buffers, int light, AbstractClientPlayer player,
                           float walk, float walkAmount, float partial, float age, float yaw, float pitch) {
            boolean useFlex = StanceFlexClientActions.poseThirdPerson(player, partial) != null;
            if (useFlex) {
                StanceFlexGeometryRenderer.Armor.renderFor(player,
                        () -> flex.render(pose, buffers, light, player, walk, walkAmount, partial, age, yaw, pitch));
            } else original.render(pose, buffers, light, player, walk, walkAmount, partial, age, yaw, pitch);
        }
    }

    private static final class FlexAttachmentLayer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
        private final RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> original;
        private final boolean head;
        private FlexAttachmentLayer(PlayerRenderer renderer,
                                    RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> original, boolean head) {
            super(renderer); this.original = original; this.head = head;
        }
        @Override public void render(PoseStack pose, MultiBufferSource buffers, int light, AbstractClientPlayer player,
                                     float walk, float walkAmount, float partial, float age, float yaw, float pitch) {
            pose.pushPose();
            try {
                StanceFlexClientActions.Pose flex = StanceFlexClientActions.poseThirdPerson(player, partial);
                if (flex != null) {
                    if (head) {
                        float[] p = flex.frame().head();
                        var part = getParentModel().head;
                        float x = (flex.mirrored() ? 1 : -1) * p[0];
                        pose.translate((x-part.x)*flex.weight()/16, (24-p[1]-part.y)*flex.weight()/16,
                                (p[2]-part.z)*flex.weight()/16);
                    } else if (getParentModel() instanceof SuppliedSpearPlayerModel model) {
                        if (original.getClass() == net.minecraft.client.renderer.entity.layers.CapeLayer.class)
                            model.applyCapeAttachment(pose, player);
                        else model.applyBodyAttachment(pose, player);
                    } else {
                        var matrix = StanceFlexGeometryRenderer.bodyAttachment(flex);
                        pose.mulPoseMatrix(matrix);
                        if (Math.abs(matrix.determinant3x3()) > 1.0E-7F)
                            pose.last().normal().mul(new org.joml.Matrix3f(matrix).invert().transpose());
                    }
                } else if (!head && getParentModel() instanceof SuppliedSpearPlayerModel model) {
                    if (original.getClass() == net.minecraft.client.renderer.entity.layers.CapeLayer.class)
                        model.applyCapeAttachment(pose, player);
                    else model.applyBodyAttachment(pose, player);
                }
                original.render(pose,buffers,light,player,walk,walkAmount,partial,age,yaw,pitch);
            } finally { pose.popPose(); }
        }
    }

    /** Decorate only the exact vanilla layer; keep its equipment, texture, foil and wing animation. */
    private static final class BoundElytraLayer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
        private final RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> original;

        private BoundElytraLayer(PlayerRenderer renderer,
                                RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> original) {
            super(renderer);
            this.original = original;
        }

        @Override
        public void render(PoseStack pose, MultiBufferSource buffers, int light, AbstractClientPlayer player,
                           float walk, float walkAmount, float partial, float age, float yaw, float pitch) {
            pose.pushPose();
            try {
                if (getParentModel() instanceof SuppliedSpearPlayerModel model)
                    model.applyElytraAttachment(pose, player);
                original.render(pose, buffers, light, player, walk, walkAmount, partial, age, yaw, pitch);
            } finally {
                pose.popPose();
            }
        }
    }

    private static final class MainHandLayer extends PlayerItemInHandLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
        private final RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> original;
        private final ItemInHandRenderer handRenderer;

        private MainHandLayer(PlayerRenderer renderer, ItemInHandRenderer handRenderer,
                              RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> original) {
            super(renderer, handRenderer);
            this.original = original;
            this.handRenderer = handRenderer;
        }

        @Override
        public void render(PoseStack pose, MultiBufferSource buffers, int light, AbstractClientPlayer player,
                           float walk, float walkAmount, float partial, float age, float yaw, float pitch) {
            if (!PhalanxClientActions.showing(player) && !PhalanxClientActions.animating(player)
                    && !StanceFlexClientActions.hideShield(player, partial)
                    && StanceFlexClientActions.poseThirdPerson(player, net.minecraft.client.Minecraft.getInstance().getFrameTime()) == null
                    && !SpearOrdinaryClientActions.active(player)
                    && !SpearPoseTransitions.hasHistory(player, "third-main")
                    && !SpearPoseTransitions.hasHistory(player, "third-off")
                    && !SpearAfterimageRenderer.hasTrail(player, "third-main")
                    && !SpearOffhandPriorityEvents.suppressOffhand(player)
                    && !((player.isPassenger() || player.isFallFlying())
                    && player.getMainHandItem().getItem() instanceof com.sheralle.knightsedge.item.SpearItem)) {
                original.render(pose, buffers, light, player, walk, walkAmount, partial, age, yaw, pitch);
            } else {
                super.render(pose, buffers, light, player, walk, walkAmount, partial, age, yaw, pitch);
            }
        }

        @Override
        protected void renderArmWithItem(LivingEntity entity, ItemStack stack, ItemDisplayContext context,
                                         HumanoidArm arm, PoseStack pose, MultiBufferSource buffers, int light) {
            if (arm != entity.getMainArm() && ShieldSpearClientActions.shield(stack)
                    && StanceFlexClientActions.hideShield(entity,
                    net.minecraft.client.Minecraft.getInstance().getFrameTime())) {
                SpearPoseTransitions.forget(entity, "third-off");
                return;
            }
            if (arm != entity.getMainArm() && !ShieldSpearClientActions.shield(stack)
                    && (SpearOffhandPriorityEvents.suppressOffhand(entity)
                    || PhalanxClientActions.showing(entity) || SpearOrdinaryClientActions.active(entity))) return;
            String channel = arm == entity.getMainArm() ? "third-main" : "third-off";
            org.joml.Matrix4f base = new org.joml.Matrix4f(pose.last().pose());
            org.joml.Matrix3f baseNormal = new org.joml.Matrix3f(pose.last().normal());
            pose.pushPose();
            try {
                var flexPose = StanceFlexClientActions.poseThirdPerson(entity, net.minecraft.client.Minecraft.getInstance().getFrameTime());
                if (flexPose != null && (!flexPose.spearThrust() || arm == entity.getMainArm())) {
                    SpearPoseTransitions.forget(entity, channel);
                    PoseStack vanillaHand = new PoseStack();
                    getParentModel().translateToHand(arm,vanillaHand);
                    vanillaHand.mulPose(com.mojang.math.Axis.XP.rotationDegrees(-90));
                    vanillaHand.mulPose(com.mojang.math.Axis.YP.rotationDegrees(180));
                    boolean left = arm == HumanoidArm.LEFT;
                    vanillaHand.translate((left ? -1 : 1) / 16F,0.125,-0.625);
                    net.minecraft.client.Minecraft.getInstance().getItemRenderer().getModel(stack,entity.level(),entity,0)
                            .getTransforms().getTransform(context).apply(left,vanillaHand);
                    org.joml.Matrix4f suppliedExit = PhalanxClientActions.flexExitTransform(entity,
                            arm != entity.getMainArm(), false, net.minecraft.client.Minecraft.getInstance().getFrameTime());
                    var entry = StanceFlexClientActions.entry(entity, channel,
                            net.minecraft.client.Minecraft.getInstance().getFrameTime());
                    if (entry.length == 1) suppliedExit = entry[0];
                    if (StanceFlexClientActions.weapon(pose, entity, arm != entity.getMainArm(),
                            suppliedExit != null ? suppliedExit : vanillaHand.last().pose(), channel)) {
                        handRenderer.renderItem(entity, stack, ItemDisplayContext.NONE, false, pose, buffers, light);
                        if (arm == entity.getMainArm()) {
                            SpearAfterimageRenderer.recordAndRender(entity, channel, stack, pose, buffers, light, handRenderer);
                            WeaponBladeTrailRenderer.recordThirdPerson(entity, stack, pose);
                        }
                        return;
                    }
                }
                if (arm != entity.getMainArm() && PhalanxClientActions.transformShield(pose, entity,
                        net.minecraft.client.Minecraft.getInstance().getFrameTime())) {
                    SpearPoseTransitions.item(entity, channel, pose, base, baseNormal,
                            net.minecraft.client.Minecraft.getInstance().getFrameTime());
                    handRenderer.renderItem(entity, stack, ItemDisplayContext.NONE, false, pose, buffers, light);
                    return;
                }
                if (arm == entity.getMainArm()) {
                    if (PhalanxClientActions.transformThirdPerson(pose, entity)) {
                        SpearPoseTransitions.item(entity, channel, pose, base, baseNormal,
                                net.minecraft.client.Minecraft.getInstance().getFrameTime());
                        handRenderer.renderItem(entity, stack, ItemDisplayContext.NONE, false, pose, buffers, light);
                        SpearAfterimageRenderer.recordAndRender(entity, channel, stack, pose, buffers, light, handRenderer);
                        WeaponBladeTrailRenderer.recordThirdPerson(entity, stack, pose);
                        return;
                    }
                }
                if (SpearPoseTransitions.hasHistory(entity, channel)) {
                    getParentModel().translateToHand(arm, pose);
                    pose.mulPose(com.mojang.math.Axis.XP.rotationDegrees(-90));
                    pose.mulPose(com.mojang.math.Axis.YP.rotationDegrees(180));
                    boolean left = arm == HumanoidArm.LEFT;
                    pose.translate((left ? -1 : 1) / 16F, 0.125, -0.625);
                    net.minecraft.client.Minecraft.getInstance().getItemRenderer().getModel(stack, entity.level(), entity, 0)
                            .getTransforms().getTransform(context).apply(left, pose);
                    SpearPoseTransitions.item(entity, channel, pose, base, baseNormal,
                            net.minecraft.client.Minecraft.getInstance().getFrameTime());
                    handRenderer.renderItem(entity, stack, ItemDisplayContext.NONE, false, pose, buffers, light);
                    if (arm == entity.getMainArm()) {
                        SpearAfterimageRenderer.recordAndRender(entity, channel, stack, pose, buffers, light, handRenderer);
                        WeaponBladeTrailRenderer.recordThirdPerson(entity, stack, pose);
                    }
                    // Keep horseback & elytra transition history alive so idle <-> attack <-> charge always blends!
                    if (!entity.isPassenger() && !entity.isFallFlying()) SpearPoseTransitions.retireSettled(entity, channel);
                    return;
                }
                if (arm == entity.getMainArm() && (entity.isPassenger() || entity.isFallFlying())
                        && stack.getItem() instanceof com.sheralle.knightsedge.item.SpearItem) {
                    PoseStack snap = new PoseStack();
                    getParentModel().translateToHand(arm, snap);
                    snap.mulPose(com.mojang.math.Axis.XP.rotationDegrees(-90));
                    snap.mulPose(com.mojang.math.Axis.YP.rotationDegrees(180));
                    boolean left = arm == HumanoidArm.LEFT;
                    snap.translate((left ? -1 : 1) / 16F, 0.125, -0.625);
                    net.minecraft.client.Minecraft.getInstance().getItemRenderer().getModel(stack, entity.level(), entity, 0)
                            .getTransforms().getTransform(context).apply(left, snap);
                    SpearPoseTransitions.seedIdle(entity, channel, new org.joml.Matrix4f[]{new org.joml.Matrix4f(snap.last().pose())},
                            net.minecraft.client.Minecraft.getInstance().getFrameTime());
                }
                super.renderArmWithItem(entity, stack, context, arm, pose, buffers, light);
            } finally {
                pose.popPose();
            }
        }
    }
}
