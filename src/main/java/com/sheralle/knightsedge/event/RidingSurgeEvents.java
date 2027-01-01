package com.sheralle.knightsedge.event;

import com.mojang.logging.LogUtils;
import com.sheralle.knightsedge.config.KnightsEdgeConfig;
import com.sheralle.knightsedge.damage.ActiveSkillDamageTypes;
import com.sheralle.knightsedge.item.GeItem;
import com.sheralle.knightsedge.network.RidingSurgeNetwork;
import com.sheralle.knightsedge.registry.ModEnchantments;
import com.sheralle.knightsedge.registry.ModSounds;
import com.sheralle.knightsedge.util.PlayerMotionTracker;
import com.sheralle.knightsedge.util.SpearCombatMath;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.slf4j.Logger;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Server-authoritative Ge mobile crescent sweep (mounted LMB left crescent, mounted RMB right crescent /
 * Riding Surge, and elytra Riding Surge). Damage is strictly synced to active blade-cleave ticks and
 * progressive trajectory sectors so targets are only struck when the blade physically sweeps through them.
 */
public final class RidingSurgeEvents {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final double SWEEP_REACH = 5.5D;
    private static final double VERTICAL_TOLERANCE = 2.6D;
    private static final double KNOCKBACK_STRENGTH = 1.25D;

    private final PlayerMotionTracker motion = new PlayerMotionTracker(5);
    private final Map<UUID, Long> readyAtRight = new HashMap<>();
    private final Map<UUID, Long> readyAtLeft = new HashMap<>();
    private final Map<UUID, PendingSweep> sweeps = new HashMap<>();

    private static final class PendingSweep {
        final ServerLevel level;
        final long startTick;
        final boolean flight;
        final boolean leftSlash;
        final boolean enhanced;
        final double skillRatio;
        final double reach;
        final ItemStack stack;
        final Set<UUID> hitTargets = new HashSet<>();

        PendingSweep(ServerLevel level, long startTick, boolean flight, boolean leftSlash,
                     boolean enhanced, double skillRatio, double reach, ItemStack stack) {
            this.level = level;
            this.startTick = startTick;
            this.flight = flight;
            this.leftSlash = leftSlash;
            this.enhanced = enhanced;
            this.skillRatio = skillRatio;
            this.reach = reach;
            this.stack = stack;
        }
    }

    @SubscribeEvent
    public void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)) return;
        ServerLevel serverLevel = player.serverLevel();
        long now = serverLevel.getGameTime();
        motion.record(player, now);

        PendingSweep sweep = sweeps.get(player.getUUID());
        if (sweep == null) return;

        if (!isSweepStillValid(player, sweep)) {
            sweeps.remove(player.getUUID());
            return;
        }

        long age = now - sweep.startTick;
        Vec3 flatForward = horizontalFacing(player);
        Vec3 right = new Vec3(-flatForward.z, 0.0D, flatForward.x);
        double sideSign = sweep.leftSlash ? -1.0D : 1.0D;

        if (!sweep.flight) {
            // Mounted Ge 10-tick crescent cleave (Top-Center-Front -> Downward-Outward-Back):
            // age 0..1: windup raise (ZERO damage)
            // age 2: blade crests top-center-front and initiates whip cut (whoosh sound, ZERO early damage)
            // age 3: Front-Center -> Front-Flank sector [-18°, +66°]
            // age 4: Front-Flank -> Outer-Flank sector [+45°, +112°]
            // age 5: Outer-Flank -> Back-Flank sector [+92°, +145°]
            if (age == 2) {
                serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
                        ModSounds.GE_HOOK_SWING.get(), SoundSource.PLAYERS, 1.0F,
                        sweep.enhanced ? 1.18F : 1.02F);
                if (sweep.enhanced) {
                    emitWindWisp(serverLevel, player, flatForward, right, sideSign, 15.0D, 1.30D, false);
                }
            } else if (age == 3) {
                if (sweep.enhanced) {
                    emitWindWisp(serverLevel, player, flatForward, right, sideSign, 52.0D, 0.72D, false);
                }
                applyTrajectorySectorHits(player, serverLevel, sweep, flatForward, right, sideSign, -18.0D, 66.0D, true, age);
            } else if (age == 4) {
                if (sweep.enhanced) {
                    emitWindWisp(serverLevel, player, flatForward, right, sideSign, 88.0D, 0.12D, false);
                }
                applyTrajectorySectorHits(player, serverLevel, sweep, flatForward, right, sideSign, 45.0D, 112.0D, false, age);
            } else if (age == 5) {
                if (sweep.enhanced) {
                    emitWindWisp(serverLevel, player, flatForward, right, sideSign, 122.0D, -0.32D, false);
                }
                applyTrajectorySectorHits(player, serverLevel, sweep, flatForward, right, sideSign, 92.0D, 145.0D, false, age);
            }
            if (age >= 6) {
                sweeps.remove(player.getUUID());
            }
        } else {
            // Elytra 16-tick aerial crescent cleave (windup 0..2, whoosh at 3, progressive front-wide cleave 4..8).
            if (age == 3) {
                serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
                        ModSounds.GE_HOOK_SWING.get(), SoundSource.PLAYERS, 1.0F, 1.18F);
                emitWindWisp(serverLevel, player, flatForward, right, 1.0D, 42.0D, 0.0D, true);
            } else if (age >= 4 && age <= 8) {
                double t = (age - 4) / 4.0D;
                emitWindWisp(serverLevel, player, flatForward, right, 1.0D, 42.0D - 84.0D * t, 0.0D, true);
                applyTrajectorySectorHits(player, serverLevel, sweep, flatForward, right, 1.0D, -75.0D, 75.0D, true, age);
            }
            if (age >= 9) {
                sweeps.remove(player.getUUID());
            }
        }
    }

    @SubscribeEvent
    public void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.getEntity().getUUID();
        readyAtRight.remove(id);
        readyAtLeft.remove(id);
        sweeps.remove(id);
    }

    @SubscribeEvent
    public void onServerStopped(ServerStoppedEvent event) {
        readyAtRight.clear();
        readyAtLeft.clear();
        sweeps.clear();
    }

    public void handleCast(ServerPlayer player, boolean leftSlash) {
        if (!player.isAlive() || player.isSpectator() || player.isSleeping() || player.isUsingItem()) return;
        if (player.containerMenu != player.inventoryMenu || player.noPhysics) return;
        if (SpearActiveSkillEvents.isSkillExecuting(player) || StanceEvents.blocksOtherSkills(player)) return;
        boolean flight = player.isFallFlying();
        if (leftSlash && flight) return; // Left crescent is mounted-only; elytra LMB uses vanilla flight attack.
        if (!player.isPassenger() && !flight) return;
        ItemStack stack = player.getMainHandItem();
        if (!(stack.getItem() instanceof GeItem)) return;

        int level = leftSlash ? 0 : EnchantmentHelper.getItemEnchantmentLevel(ModEnchantments.RIDING_SURGE.get(), stack);
        boolean enhanced = !leftSlash && level > 0;
        if (flight && !enhanced) return;

        long now = player.serverLevel().getGameTime();
        PendingSweep existing = sweeps.get(player.getUUID());
        if (existing != null && now - existing.startTick < (existing.flight ? 9L : 6L)) {
            return;
        }
        Map<UUID, Long> cdMap = leftSlash ? readyAtLeft : readyAtRight;
        if (now < cdMap.getOrDefault(player.getUUID(), 0L)) {
            return;
        }

        int cooldown;
        double skillRatio;
        if (enhanced) {
            int baseCooldown = Math.max(10, KnightsEdgeConfig.COMMON_SPEC.isLoaded()
                    ? KnightsEdgeConfig.GE_RIDING_SURGE_COOLDOWN_TICKS.get() : 60);
            int balanceLevel = EnchantmentHelper.getItemEnchantmentLevel(ModEnchantments.BALANCE.get(), stack);
            cooldown = com.sheralle.knightsedge.util.SpearSkillParameters.ridingSurgeCooldownTicks(baseCooldown, balanceLevel);
            double baseRatio = KnightsEdgeConfig.COMMON_SPEC.isLoaded()
                    ? KnightsEdgeConfig.GE_RIDING_SURGE_DAMAGE_RATIO.get() : 1.35D;
            double levelBonus = KnightsEdgeConfig.COMMON_SPEC.isLoaded()
                    ? KnightsEdgeConfig.GE_RIDING_SURGE_LEVEL_BONUS.get() : 0.20D;
            skillRatio = Math.max(0.1D, baseRatio + (level - 1) * levelBonus);
        } else {
            double atkDelay = player.getCurrentItemAttackStrengthDelay();
            int minTicks = leftSlash ? 12 : 14;
            cooldown = Double.isFinite(atkDelay) && atkDelay > 0.0D ? Math.max(minTicks, (int) Math.ceil(atkDelay)) : 20;
            skillRatio = 1.0D;
        }

        cdMap.put(player.getUUID(), now + cooldown);
        if (enhanced) player.getCooldowns().addCooldown(stack.getItem(), cooldown);
        player.resetAttackStrengthTicker();

        double reach = enhanced ? SWEEP_REACH : Math.max(4.5D, player.getEntityReach());
        sweeps.put(player.getUUID(), new PendingSweep(
                player.serverLevel(), now, flight, leftSlash, enhanced, skillRatio, reach, stack));

        // Broadcast crescent slash animation to tracking clients + local player; damage runs strictly on cleave ticks!
        RidingSurgeNetwork.broadcast(player, flight, leftSlash);
    }

    private static boolean isSweepStillValid(ServerPlayer player, PendingSweep sweep) {
        if (!player.isAlive() || player.isRemoved() || player.isSpectator() || player.isSleeping()) return false;
        if (player.level() != sweep.level) return false;
        if (!(player.getMainHandItem().getItem() instanceof GeItem)) return false;
        return sweep.flight ? player.isFallFlying() : player.isPassenger();
    }

    private static Vec3 horizontalFacing(ServerPlayer player) {
        Vec3 flatForward = SpearCombatMath.normalizeHorizontal(player.getLookAngle());
        if (flatForward.lengthSqr() < 1.0E-6D) {
            flatForward = Vec3.directionFromRotation(0.0F, player.getYRot());
        }
        return flatForward;
    }

    private static void emitWindWisp(ServerLevel serverLevel, ServerPlayer player, Vec3 flatForward, Vec3 right,
                                     double sideSign, double angleDeg, double arcY, boolean flight) {
        double baseY = player.getY() + player.getBbHeight() * (flight ? 0.45D : 0.62D);
        double ang = Math.toRadians(angleDeg);
        Vec3 dir = flatForward.scale(Math.cos(ang)).add(right.scale(sideSign * Math.sin(ang)));
        Vec3 pt = new Vec3(player.getX(), baseY + arcY, player.getZ()).add(dir.scale(3.15D));
        serverLevel.sendParticles(ParticleTypes.CLOUD, pt.x, pt.y, pt.z, 1, 0.05D, 0.04D, 0.05D, 0.015D);
    }

    private static void applyTrajectorySectorHits(ServerPlayer player, ServerLevel serverLevel, PendingSweep sweep,
                                                  Vec3 flatForward, Vec3 right, double sideSign,
                                                  double minDeg, double maxDeg, boolean allowCenterOverlap, long age) {
        Vec3 origin = player.getEyePosition();
        DamageSource source = sweep.enhanced
                ? ActiveSkillDamageTypes.ridingSurge(player, origin)
                : player.damageSources().playerAttack(player);
        double reach = sweep.reach;
        AABB box = player.getBoundingBox().inflate(reach, VERTICAL_TOLERANCE, reach);
        double baseAttack = player.getAttributeValue(Attributes.ATTACK_DAMAGE);
        Vec3 knockDir = sweep.flight
                ? flatForward
                : flatForward.scale(0.65D).add(right.scale(sideSign * 0.76D)).normalize();

        int hits = 0;
        for (LivingEntity target : serverLevel.getEntitiesOfClass(LivingEntity.class, box)) {
            if (!isEligibleTarget(player, target)) continue;
            if (sweep.hitTargets.contains(target.getUUID())) continue;

            Vec3 toTarget = target.getBoundingBox().getCenter().subtract(origin);
            if (Math.abs(toTarget.y) > VERTICAL_TOLERANCE) continue;
            double horizDist = Math.hypot(toTarget.x, toTarget.z);
            if (horizDist > reach + target.getBbWidth() * 0.5D) continue;

            Vec3 flatTo = SpearCombatMath.normalizeHorizontal(toTarget);
            double angleDeg;
            if (flatTo.lengthSqr() < 1.0E-6D) {
                if (!allowCenterOverlap) continue;
                angleDeg = 0.0D;
            } else {
                double fwdDot = flatTo.dot(flatForward);
                double sideDot = flatTo.dot(right) * sideSign;
                angleDeg = Math.toDegrees(Math.atan2(sideDot, fwdDot));
                if (angleDeg < minDeg || angleDeg > maxDeg) continue;
            }

            sweep.hitTargets.add(target.getUUID());

            // Break raised shields during enhanced Riding Surge heavy iron-cavalry sweep.
            if (sweep.enhanced && target.isDamageSourceBlocked(source)) {
                if (target instanceof Player targetPlayer) {
                    targetPlayer.disableShield(true);
                }
                serverLevel.playSound(null, target.getX(), target.getY(), target.getZ(),
                        SoundEvents.SHIELD_BREAK, SoundSource.PLAYERS, 0.9F, 1.0F);
                serverLevel.sendParticles(ParticleTypes.CRIT, target.getX(), target.getY() + target.getBbHeight() * 0.6D,
                        target.getZ(), 10, 0.25D, 0.25D, 0.25D, 0.12D);
            }

            ItemStack mainHand = player.getMainHandItem();
            float enchBonus = EnchantmentHelper.getDamageBonus(mainHand, target.getMobType());
            float damage = (float) ((baseAttack + enchBonus) * sweep.skillRatio);
            float before = target.getHealth() + target.getAbsorptionAmount();
            if (Float.isFinite(damage) && damage > 0.0F && target.hurt(source, damage)
                    && target.getHealth() + target.getAbsorptionAmount() < before) {
                hits++;
                target.setLastHurtByPlayer(player);
                int fireAspect = EnchantmentHelper.getFireAspect(player);
                if (fireAspect > 0) {
                    target.setSecondsOnFire(fireAspect * 4);
                }
                double kb = sweep.enhanced ? KNOCKBACK_STRENGTH : 0.60D;
                target.knockback(kb, -knockDir.x, -knockDir.z);
                target.hurtMarked = true;
                if (sweep.enhanced) {
                    SpearPoisonEvents.afterSkillDamage(player, target, mainHand, before);
                    serverLevel.sendParticles(ParticleTypes.CRIT, target.getX(),
                            target.getY() + target.getBbHeight() * 0.55D, target.getZ(), 8, 0.28D, 0.25D, 0.28D, 0.14D);
                }
                LOGGER.debug("Mounted Ge sweep hit | player={} | target={} | side={} | age={} | angleDeg={} | horizDist={} | damage={}",
                        player.getScoreboardName(), target.getScoreboardName(), sweep.leftSlash ? "LEFT" : "RIGHT",
                        age, String.format(java.util.Locale.ROOT, "%.1f", angleDeg),
                        String.format(java.util.Locale.ROOT, "%.2f", horizDist),
                        String.format(java.util.Locale.ROOT, "%.2f", damage));
            }
        }

        if (hits > 0) {
            player.getMainHandItem().hurtAndBreak(1, player,
                    p -> p.broadcastBreakEvent(EquipmentSlot.MAINHAND));
            serverLevel.playSound(null, player.getX(), player.getY(), player.getZ(),
                    sweep.enhanced ? ModSounds.GE_SMASH_IMPACT.get() : ModSounds.GE_HOOK_HIT.get(),
                    SoundSource.PLAYERS, 0.95F, sweep.enhanced ? 1.12F : 1.04F);
        }
    }

    private static boolean isEligibleTarget(ServerPlayer player, LivingEntity target) {
        if (target == player || target.getRootVehicle() == player.getRootVehicle()
                || !target.isAlive() || target.isSpectator()) return false;
        if (player.isAlliedTo(target) || target.isAlliedTo(player)) return false;
        if (target instanceof OwnableEntity owned && owned.getOwner() != null
                && (owned.getOwner() == player || player.isAlliedTo(owned.getOwner()))) return false;
        if (target instanceof Player other && (!player.server.isPvpAllowed() || !player.canHarmPlayer(other)
                || other.getAbilities().invulnerable)) return false;
        return player.hasLineOfSight(target);
    }
}
