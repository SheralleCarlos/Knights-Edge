package com.sheralle.knightsedge.event;

import com.sheralle.knightsedge.block.PoisonCauldronBlock;
import com.sheralle.knightsedge.registry.ModMobEffects;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

public class AcidCorrosionEvents {
    private static final double ACID_ASCENT_MULTIPLIER = 0.25D;
    private static final double ACID_ASCENT_CAP = 0.08D;
    private static final double ACID_AIR_HORIZONTAL_MULTIPLIER = 0.72D;
    private static final double CAULDRON_ASCENT_CAP = 0.10D;
    private static final double CAULDRON_ASCENT_MULTIPLIER = 0.45D;
    private static final double CAULDRON_HORIZONTAL_MULTIPLIER = 0.45D;
    private static final double CAULDRON_VERTICAL_DAMPING = 0.85D;

    @SubscribeEvent
    public void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.player.level().isClientSide()) {
            return;
        }

        Player player = event.player;
        if (player.isSpectator() || player.getAbilities().flying || player.isPassenger() || player.isFallFlying()) {
            return;
        }

        boolean hasAcidCorrosion = player.hasEffect(ModMobEffects.ACID_CORROSION.get());
        boolean insidePoisonLiquid = PoisonCauldronBlock.isEntityInsidePoisonLiquid(player.level(), player);
        if (!hasAcidCorrosion && !insidePoisonLiquid) {
            return;
        }

        Vec3 motion = player.getDeltaMovement();
        Vec3 adjustedMotion = motion;

        if (insidePoisonLiquid) {
            adjustedMotion = applyPoisonCauldronViscosity(adjustedMotion);
        }

        if (hasAcidCorrosion) {
            adjustedMotion = applyAcidCorrosionJumpSuppression(player, adjustedMotion);
        }

        if (!adjustedMotion.equals(motion)) {
            player.setDeltaMovement(adjustedMotion);
            if (player instanceof ServerPlayer serverPlayer) {
                serverPlayer.hurtMarked = true;
            }
        }
    }

    private static Vec3 applyPoisonCauldronViscosity(Vec3 motion) {
        double adjustedX = motion.x * CAULDRON_HORIZONTAL_MULTIPLIER;
        double adjustedZ = motion.z * CAULDRON_HORIZONTAL_MULTIPLIER;
        double adjustedY = motion.y;

        if (motion.y > 0.0D) {
            adjustedY = Math.min(CAULDRON_ASCENT_CAP, motion.y * CAULDRON_ASCENT_MULTIPLIER);
        } else if (motion.y < 0.0D) {
            adjustedY = motion.y * CAULDRON_VERTICAL_DAMPING;
        }

        return new Vec3(adjustedX, adjustedY, adjustedZ);
    }

    private static Vec3 applyAcidCorrosionJumpSuppression(Player player, Vec3 motion) {
        if (motion.y <= 0.0D) {
            return motion;
        }

        double adjustedY = Math.min(ACID_ASCENT_CAP, motion.y * ACID_ASCENT_MULTIPLIER);
        double adjustedX = motion.x;
        double adjustedZ = motion.z;

        if (!player.onGround()) {
            adjustedX *= ACID_AIR_HORIZONTAL_MULTIPLIER;
            adjustedZ *= ACID_AIR_HORIZONTAL_MULTIPLIER;
        }

        return new Vec3(adjustedX, adjustedY, adjustedZ);
    }
}
