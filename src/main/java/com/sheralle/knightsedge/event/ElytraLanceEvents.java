package com.sheralle.knightsedge.event;

import com.sheralle.knightsedge.KnightsEdge;
import com.sheralle.knightsedge.item.GeItem;
import com.sheralle.knightsedge.item.SpearItem;
import com.sheralle.knightsedge.registry.ModSounds;
import com.sheralle.knightsedge.util.PlayerMotionTracker;
import com.sheralle.knightsedge.util.SpearCombatMath;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * Elytra spear lance mechanic:
 *  - Hard-bans LMB attacks while fall-flying with non-Ge SpearItem (both client & server).
 *  - RMB hold continuously couches the lance forward and deals 3-axis relative-speed-scaled
 *    kinetic damage (reusing SpearCombatMath.computeKineticMultiplier) along the forward line.
 *  - Leaves Ge (长戈), ground spear, and mounted spear completely untouched.
 */
@Mod.EventBusSubscriber(modid = KnightsEdge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ElytraLanceEvents {
    public static final double LANCE_REACH = 5.2D;
    public static final double LANCE_HALF_WIDTH = 0.95D;
    public static final double MIN_CLOSING_SPEED = 0.25D;
    public static final long TARGET_COOLDOWN_TICKS = 16L;

    private static final PlayerMotionTracker MOTION = new PlayerMotionTracker(5);
    private static final Map<UUID, Map<UUID, Long>> HIT_COOLDOWNS = new HashMap<>();
    private static long lastCleanupTick = -1L;

    private ElytraLanceEvents() { }

    public static boolean isSpearNotGe(ItemStack stack) {
        return stack.getItem() instanceof SpearItem && !(stack.getItem() instanceof GeItem);
    }

    public static boolean isHoldingElytraLance(Player player) {
        return player != null && player.isAlive() && player.isFallFlying()
                && player.isUsingItem() && player.getUsedItemHand() == InteractionHand.MAIN_HAND
                && isSpearNotGe(player.getUseItem());
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onAttackEntity(AttackEntityEvent event) {
        Player player = event.getEntity();
        if (player.isFallFlying() && isSpearNotGe(player.getMainHandItem())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Player player = event.player;
        Level level = player.level();
        if (level.isClientSide()) return;

        long now = level.getGameTime();
        MOTION.record(player, now);
        if (now != lastCleanupTick && (now % 40L) == 0L) {
            lastCleanupTick = now;
            MOTION.cleanup(now);
            cleanupCooldowns(now);
        }

        // Cleanly release the lance couch the moment the player lands or stops gliding.
        if (!player.isFallFlying()) {
            if (player.isUsingItem() && player.getUsedItemHand() == InteractionHand.MAIN_HAND
                    && isSpearNotGe(player.getUseItem())) {
                player.stopUsingItem();
            }
            return;
        }
        if (!(player instanceof ServerPlayer serverPlayer) || !isHoldingElytraLance(serverPlayer)) return;

        Vec3 look = serverPlayer.getLookAngle();
        if (look.lengthSqr() < 1.0E-6D) return;
        look = look.normalize();

        Vec3 eye = serverPlayer.getEyePosition();
        Vec3 tip = eye.add(look.scale(LANCE_REACH));
        AABB search = new AABB(eye, tip).inflate(LANCE_HALF_WIDTH + 0.35D);
        Vec3 ownerMotion = MOTION.getBestRecentMotion(serverPlayer, now);
        ItemStack stack = serverPlayer.getUseItem();
        Map<UUID, Long> cds = HIT_COOLDOWNS.computeIfAbsent(serverPlayer.getUUID(), k -> new HashMap<>());

        for (LivingEntity target : level.getEntitiesOfClass(LivingEntity.class, search)) {
            if (target == serverPlayer || !target.isAlive() || target.isSpectator()
                    || target.isInvulnerable() || target.isPassengerOfSameVehicle(serverPlayer)
                    || serverPlayer.isAlliedTo(target)) continue;
            Long prevHit = cds.get(target.getUUID());
            if (prevHit != null && now >= prevHit && now - prevHit < TARGET_COOLDOWN_TICKS) continue;

            Vec3 center = target.getBoundingBox().getCenter();
            Vec3 relPos = center.subtract(eye);
            double along = relPos.dot(look);
            double halfBb = target.getBbWidth() * 0.5D;
            if (along < 0.3D || along > LANCE_REACH + halfBb) continue;
            Vec3 closest = eye.add(look.scale(Math.max(0.0D, Math.min(LANCE_REACH, along))));
            if (center.distanceToSqr(closest) > (LANCE_HALF_WIDTH + halfBb) * (LANCE_HALF_WIDTH + halfBb)) continue;
            if (level.clip(new ClipContext(eye, center, ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE, serverPlayer)).getType() != HitResult.Type.MISS) continue;

            Vec3 targetMotion = target instanceof Player targetPlayer
                    ? MOTION.getBestRecentMotion(targetPlayer, now)
                    : SpearCombatMath.computeMotion3D(target);
            double relativeSpeed = SpearCombatMath.computeRelativeSpeed3D(look, ownerMotion, targetMotion);
            if (!Double.isFinite(relativeSpeed) || relativeSpeed < MIN_CLOSING_SPEED) continue;

            double base = serverPlayer.getAttributeValue(Attributes.ATTACK_DAMAGE)
                    + EnchantmentHelper.getDamageBonus(stack, target.getMobType());
            double kinetic = SpearCombatMath.computeKineticMultiplier(relativeSpeed);
            float amount = (float) (base * kinetic);
            if (!Float.isFinite(amount) || amount <= 0.0F) continue;

            float before = target.getHealth() + target.getAbsorptionAmount();
            boolean accepted = target.hurt(serverPlayer.damageSources().playerAttack(serverPlayer), amount);
            if (accepted) {
                cds.put(target.getUUID(), now);
                SpearPoisonEvents.afterSkillDamage(serverPlayer, target, stack, before);
                stack.hurtAndBreak(1, serverPlayer, p -> p.broadcastBreakEvent(InteractionHand.MAIN_HAND));
                if (target.getHealth() + target.getAbsorptionAmount() < before) {
                    SpearCombatEvents.recordKineticFeedback(serverPlayer, (float) base, amount, kinetic, relativeSpeed);
                }
                level.playSound(null, target.getX(), target.getY(), target.getZ(),
                        ModSounds.SPEAR_ELYTRA_STRIKE.get(), SoundSource.PLAYERS,
                        1.0F, 0.94F + level.random.nextFloat() * 0.14F);
            }
        }
    }

    private static void cleanupCooldowns(long now) {
        Iterator<Map.Entry<UUID, Map<UUID, Long>>> it = HIT_COOLDOWNS.entrySet().iterator();
        while (it.hasNext()) {
            Map<UUID, Long> inner = it.next().getValue();
            inner.values().removeIf(t -> now < t || now - t >= TARGET_COOLDOWN_TICKS * 4L);
            if (inner.isEmpty()) it.remove();
        }
    }
}
