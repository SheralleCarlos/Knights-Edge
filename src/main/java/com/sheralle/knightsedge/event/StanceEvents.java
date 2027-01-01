package com.sheralle.knightsedge.event;

import com.sheralle.knightsedge.config.KnightsEdgeConfig;
import com.sheralle.knightsedge.damage.SkillDamageTypes;
import com.sheralle.knightsedge.item.SpearItem;
import com.sheralle.knightsedge.network.StanceNetwork;
import com.sheralle.knightsedge.registry.ModSounds;
import net.minecraft.sounds.SoundSource;
import com.sheralle.knightsedge.util.StanceTimeline;
import com.sheralle.knightsedge.util.StanceMovementLock;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingKnockBackEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.PlayerContainerEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

public final class StanceEvents {
    public static final UUID SPEED_MODIFIER_ID = UUID.fromString("01f4c99c-7a01-4a20-922c-9f216eb11d05");
    public static final int KEEP_ALIVE_TIMEOUT = 40;
    private static final Map<UUID, Session> SESSIONS = new HashMap<>();
    private static final Map<UUID, Ledger> LEDGERS = new HashMap<>();

    public static int stanceLevel(ItemStack stack) {
        return StanceNetwork.stanceLevel(stack);
    }

    public static int fullChargeTicks(int level) {
        return StanceNetwork.fullChargeTicks(level);
    }

    public static double multiplier(int level, int ticks) {
        return StanceNetwork.multiplier(level, ticks);
    }

    public static boolean isCharging(Player player) {
        Session session = SESSIONS.get(player.getUUID());
        return player instanceof ServerPlayer serverPlayer && session != null && session.charging && !session.released
                && valid(serverPlayer, session);
    }

    public static boolean isMovementLocked(ServerPlayer player) {
        Session session = SESSIONS.get(player.getUUID());
        return session != null && (!session.released || now(player) < session.end) && valid(player, session);
    }

    /** Includes the complete authoritative sweep/recovery lifecycle. */
    public static boolean blocksOtherSkills(ServerPlayer player) {
        return blocksWorldAction(player);
    }

    public static void handleInput(ServerPlayer player, StanceNetwork.Input input) {
        // The legacy ground input channel no longer owns ordinary acceptance or tap damage.
        StanceNetwork.sync(player, input.sequence(), StanceNetwork.Phase.CANCEL, 0, 0, false);
    }

    public record AuthorityView(long sequence, boolean released, long endTick) { }

    public static AuthorityView authorityView(ServerPlayer player) {
        Session session = SESSIONS.get(player.getUUID());
        return session == null ? null : new AuthorityView(session.sequence, session.released, session.end);
    }

    static boolean canStartAuthority(ServerPlayer player) { return eligible(player); }

    static void handleAuthorityInput(ServerPlayer player, StanceNetwork.Input input) {
        if (input.sequence() <= 0) {
            return;
        }
        Session session = SESSIONS.get(player.getUUID());
        Ledger existing = LEDGERS.get(player.getUUID());
        if (input.action() == StanceNetwork.Action.CANCEL && existing != null && existing.tap != null
                && existing.tap.sequence == input.sequence()) {
            existing.tap = null;
        }
        if (session != null && !valid(player, session)) {
            cancel(player);
            session = null;
        }
        boolean acceptable = eligible(player) && input.slot() == player.getInventory().selected
                && input.level() == stanceLevel(player.getMainHandItem())
                && input.dimension().equals(player.level().dimension().location());
        if (!acceptable) {
            if (session != null && session.sequence == input.sequence()) {
                cancel(player);
            } else if (input.action() == StanceNetwork.Action.START) {
                StanceNetwork.sync(player, input.sequence(), StanceNetwork.Phase.CANCEL, 0, 0, false);
            }
            return;
        }
        long tick = now(player);
        if (input.action() == StanceNetwork.Action.START) {
            Ledger ledger = LEDGERS.computeIfAbsent(player.getUUID(), ignored -> new Ledger());
            if (input.sequence() <= ledger.sequence) {
                return;
            }
            ledger.sequence = input.sequence();
            if (session != null || ledger.lastStartTick == tick || ledger.lastAttackTick == tick) {
                StanceNetwork.sync(player, input.sequence(), StanceNetwork.Phase.CANCEL, 0, 0, false);
                return;
            }
            ledger.lastStartTick = tick;
            ledger.tap = null;
            // Validate the common production samples before acquiring any movement/shield lease.
            StanceTimeline.requireAvailable();
            Session created = new Session(player, input.sequence(), tick);
            SESSIONS.put(player.getUUID(), created);
            StanceMovementLock.update(player, true);
            ShieldSpearEvents.stanceStarted(player);
            sync(created, true);
            return;
        }
        if (session == null || session.sequence != input.sequence()) {
            return;
        }
        if (session.released && input.action() != StanceNetwork.Action.CANCEL) return;
        switch (input.action()) {
            case KEEP_ALIVE -> session.lastKeepAlive = tick;
            case CANCEL -> cancel(player);
            case RELEASE -> {
                // Reject before removing the preparation session or committing a tap/release pose or damage.
                if (!ShieldSpearEvents.canReleaseThrust(player)) { cancel(player); return; }
                int ticks = elapsed(player, session);
                Ledger ledger = LEDGERS.get(player.getUUID());
                if (ticks <= com.sheralle.knightsedge.network.SpearThrustNetwork.TAP_MAX_TICKS && !session.charging) {
                    if (!ShieldSpearEvents.stanceReleased(player, true)) { cancel(player); return; }
                    SESSIONS.remove(player.getUUID());
                    removeSlowdown(player);
                    ledger.tap = null;
                    ledger.tapExpires = tick + KEEP_ALIVE_TIMEOUT;
                    session.phase = StanceNetwork.Phase.TAP;
                    session.phaseStart = tick;
                    session.end = tick;
                    sync(session, true);
                } else {
                    if (!ShieldSpearEvents.stanceReleased(player, false, tick + StanceTimeline.ACTION_TAIL_REAL_TICKS)) { cancel(player); return; }
                    // Keep the authoritative session through the exported sweep and recovery.
                    session.released = true;
                    session.phase = StanceNetwork.Phase.RELEASE;
                    session.releaseStart = tick;
                    session.phaseStart = tick;
                    session.end = tick + StanceTimeline.ACTION_TAIL_REAL_TICKS;
                    session.lastSweep = tick;
                    session.releaseTicks = ticks;
                    session.damage = (float) (player.getAttributeValue(Attributes.ATTACK_DAMAGE)
                            * multiplier(session.level, ticks));
                    session.facing = player.getLookAngle();
                    session.baseYaw = player.getYRot();
                    try {
                        ledger.lastSkillTick = tick;
                        ledger.tap = null;
                        // S04 fix: defer main STANCE_SWEEP sound to sweep() at elapsedTicks >= 7 (~350ms) so it aligns with the actual blade arc!
                        sync(session, true);
                    } catch (RuntimeException error) {
                        cancel(player);
                        throw error;
                    }
                }
            }
            default -> { }
        }
    }

    private static long now(ServerPlayer player) {
        return player.serverLevel().getGameTime();
    }

    private static boolean eligible(ServerPlayer player) {
        return player.isAlive() && !player.isRemoved() && !player.isSpectator()
                && !player.isPassenger() && !player.isFallFlying() && !player.isSleeping() && !player.noPhysics
                && player.connection != null && player.connection.connection.isConnected()
                && player.containerMenu == player.inventoryMenu
                && (!player.isUsingItem() || ShieldSpearEvents.allowsStanceWhileUsing(player))
                && player.getMainHandItem().getItem() instanceof SpearItem
                && stanceLevel(player.getMainHandItem()) > 0
                && !SpearActiveSkillEvents.isSkillExecuting(player);
    }

    private static boolean valid(ServerPlayer player, Session session) {
        return session.player == player && eligible(player)
                && player.getMainHandItem() == session.stack
                && player.getInventory().selected == session.slot
                && stanceLevel(player.getMainHandItem()) == session.level
                && player.level().dimension().equals(session.dimension)
                && now(player) >= session.started
                && (session.released || now(player) - session.lastKeepAlive <= KEEP_ALIVE_TIMEOUT);
    }

    private static int elapsed(ServerPlayer player, Session session) {
        return (int) Math.min(fullChargeTicks(session.level), Math.max(0L, now(player) - session.started));
    }

    public static void cancel(ServerPlayer player) {
        Ledger ledger = LEDGERS.get(player.getUUID());
        if (ledger != null) {
            ledger.tap = null;
        }
        Session session = SESSIONS.remove(player.getUUID());
        removeSlowdown(player);
        ShieldSpearEvents.stanceCanceled(player);
        if (session != null) {
            removeSlowdown(session.player);
            session.phase = StanceNetwork.Phase.CANCEL;
            session.phaseStart = now(player);
            session.end = now(player);
            sync(session, true);
        }
    }

    private static void removeSlowdown(Player player) {
        if (player instanceof ServerPlayer serverPlayer) StanceMovementLock.update(serverPlayer, false);
        else {
            var speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
            if (speed != null) speed.removeModifier(SPEED_MODIFIER_ID);
        }
    }

    private static void sweep(ServerPlayer player, Session session) {
        if (!session.sweepSoundPlayed && (now(player) - session.releaseStart) >= 7L) {
            session.sweepSoundPlayed = true;
            ModSounds.play(player.level(), player.blockPosition(), ModSounds.STANCE_SWEEP,
                    SoundSource.PLAYERS, 0.94F, 0.95F + player.getRandom().nextFloat() * 0.10F);
        }
        float damage = session.damage;
        if (!Float.isFinite(damage) || damage <= 0.0F) {
            return;
        }
        DamageSource source = SkillDamageTypes.stance(player);
        Vec3 center = player.getBoundingBox().getCenter();
        double fromSeconds = Math.max(StanceTimeline.SWEEP_START_SECONDS,
                StanceTimeline.clipSecondsFromReal((session.lastSweep - session.releaseStart) / 20.0D));
        double toSeconds = Math.min(StanceTimeline.SWEEP_END_SECONDS,
                StanceTimeline.clipSecondsFromReal((now(player) - session.releaseStart) / 20.0D));
        session.lastSweep = now(player);
        if (toSeconds < fromSeconds) return;
        AABB search = new AABB(center.x - 3.0D, center.y - 3.0D, center.z - 3.0D,
                center.x + 3.0D, center.y + 3.0D, center.z + 3.0D);
        for (LivingEntity target : player.serverLevel().getEntitiesOfClass(LivingEntity.class, search)) {
            if (!valid(player, session)) {
                break;
            }
            Vec3 targetCenter = target.getBoundingBox().getCenter();
            double sweepRadius = 3.0D + target.getBbWidth() * 0.5D;
            if (target == player || !target.isAlive() || target.isSpectator()
                    || target.isInvulnerableTo(source) || targetCenter.distanceToSqr(center) > sweepRadius * sweepRadius
                    || session.hit.contains(target.getUUID())
                    || session.retryAt.getOrDefault(target.getUUID(), 0L) > now(player)
                    || !sweptDirection(session, target, center, fromSeconds, toSeconds)
                    || allied(player, target)
                    || target instanceof Player other && (!player.server.isPvpAllowed()
                    || !player.canHarmPlayer(other) || other.getAbilities().invulnerable)) {
                continue;
            }
            if (player.level().clip(new ClipContext(center, targetCenter, ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE, player)).getType() != HitResult.Type.MISS) {
                continue;
            }
            float before = target.getHealth() + target.getAbsorptionAmount();
            session.retryAt.put(target.getUUID(), now(player) + 5);
            if (target.isDamageSourceBlocked(source)) continue;
            if (target.hurt(source, damage) && target.getHealth() + target.getAbsorptionAmount() < before) {
                session.hit.add(target.getUUID());
                session.retryAt.remove(target.getUUID());
                ModSounds.play(player.level(), target.blockPosition(), ModSounds.SPEAR_THRUST_HIT,
                        SoundSource.PLAYERS, 0.94F, 0.92F + player.getRandom().nextFloat() * 0.10F);
                SpearPoisonEvents.afterSkillDamage(player, target, session.stack, before);
                Vec3 direction = targetCenter.subtract(center);
                if (direction.horizontalDistanceSqr() < 1.0E-8D) {
                    direction = player.getLookAngle();
                }
                // Vanilla Knockback I adds 0.5 strength; resistance remains effective.
                target.knockback(0.5D, -direction.x, -direction.z);
                target.hurtMarked = true;
            }
        }
    }

    /** Subdivide by authoring sample rate, then cover each adjacent angular sector continuously. */
    private static boolean sweptDirection(Session session, LivingEntity target, Vec3 origin, double from, double to) {
        AABB box = target.getBoundingBox();
        if (box.contains(origin)) return true;
        int steps = Math.max(1, (int) Math.ceil((to - from) * 120.0D));
        Vec3 previous = StanceTimeline.directionAt(session.baseYaw, session.mirrored, from);
        for (int i = 1; i <= steps; i++) {
            Vec3 next = StanceTimeline.directionAt(session.baseYaw, session.mirrored, from + (to - from) * i / steps);
            if (box.clip(origin, origin.add(previous.scale(3))).isPresent()
                    || box.clip(origin, origin.add(next.scale(3))).isPresent()
                    || fanIntersects(box, origin, previous.scale(3), next.scale(3))) return true;
            previous = next;
        }
        return false;
    }

    /** Triangle/AABB separating-axis test: fills the sector, rather than checking only tick endpoints. */
    private static boolean fanIntersects(AABB box, Vec3 origin, Vec3 a, Vec3 b) {
        if (a.cross(b).lengthSqr() < 1.0E-12D) return false;
        Vec3 v0 = origin.subtract(box.getCenter()), v1 = v0.add(a), v2 = v0.add(b);
        Vec3 half = new Vec3(box.getXsize(), box.getYsize(), box.getZsize()).scale(0.5D);
        Vec3[] bases = {new Vec3(1, 0, 0), new Vec3(0, 1, 0), new Vec3(0, 0, 1)};
        for (Vec3 axis : bases) if (separated(axis, v0, v1, v2, half)) return false;
        if (separated(a.cross(b), v0, v1, v2, half)) return false;
        for (Vec3 edge : new Vec3[]{a, b.subtract(a), b.scale(-1)})
            for (Vec3 axis : bases) if (separated(edge.cross(axis), v0, v1, v2, half)) return false;
        return true;
    }

    private static boolean separated(Vec3 axis, Vec3 a, Vec3 b, Vec3 c, Vec3 half) {
        double x = axis.dot(a), y = axis.dot(b), z = axis.dot(c);
        double radius = Math.abs(axis.x) * half.x + Math.abs(axis.y) * half.y + Math.abs(axis.z) * half.z;
        return Math.min(x, Math.min(y, z)) > radius + 1.0E-8D
                || Math.max(x, Math.max(y, z)) < -radius - 1.0E-8D;
    }

    private static void sync(Session session, boolean nearby) {
        ServerPlayer player = session.player;
        long tick = now(player);
        Vec3 direction = session.released ? session.facing : player.getLookAngle();
        Vec3 sweepDirection = session.released
                ? StanceTimeline.directionAt(session.baseYaw, session.mirrored,
                        StanceTimeline.clipSecondsFromReal((tick - session.releaseStart) / 20.0D))
                : direction;
        StanceNetwork.sync(player, new StanceNetwork.Status(session.sequence, session.phase,
                session.released ? session.releaseTicks : elapsed(player, session), session.level,
                player.getId(), player.getUUID(), session.dimension.location(), direction, ++session.revision,
                session.started, session.phaseStart, session.end, tick,
                session.released ? session.baseYaw : player.getYRot(), session.mirrored, sweepDirection), nearby);
    }

    private static void finish(ServerPlayer player, Session session) {
        if (!SESSIONS.remove(player.getUUID(), session)) return;
        removeSlowdown(player);
        session.phase = StanceNetwork.Phase.END;
        session.phaseStart = session.end;
        try { sync(session, true); }
        finally { ShieldSpearEvents.stanceFinished(player); }
    }

    private static boolean allied(Player player, LivingEntity target) {
        if (player.isAlliedTo(target) || target.isAlliedTo(player)) {
            return true;
        }
        if (target instanceof OwnableEntity ownable && ownable.getOwner() != null) {
            return ownable.getOwner() == player || player.isAlliedTo(ownable.getOwner());
        }
        return false;
    }

    @SubscribeEvent
    public void onTick(TickEvent.PlayerTickEvent event) {
        if (!(event.player instanceof ServerPlayer player)) {
            return;
        }
        Session session = SESSIONS.get(player.getUUID());
        if (event.phase == TickEvent.Phase.START) {
            if (session != null && !valid(player, session)) cancel(player);
            else if (session != null && session.released && now(player) >= session.end) finish(player, session);
            else if (session != null) StanceMovementLock.update(player, true);
            return;
        }
        Ledger ledger = LEDGERS.get(player.getUUID());
        if (ledger != null && ledger.tap != null
                && (now(player) > ledger.tapExpires || !valid(player, ledger.tap))) {
            ledger.tap = null;
        }
        if (session == null) {
            removeSlowdown(player);
        } else if (!valid(player, session)) {
            cancel(player);
        } else {
            StanceMovementLock.update(player, true);
            if (session.released) {
                try {
                    sweep(player, session);
                    if (!valid(player, session)) { cancel(player); return; }
                    if (now(player) >= session.end) {
                        finish(player, session);
                    } else {
                        if (session.phase == StanceNetwork.Phase.RELEASE
                                && now(player) - session.releaseStart >= StanceTimeline.RECOVER_START_REAL_TICKS) {
                            session.phase = StanceNetwork.Phase.RECOVER;
                            session.phaseStart = session.releaseStart + StanceTimeline.RECOVER_START_REAL_TICKS;
                        }
                        sync(session, now(player) % 4 == 0);
                    }
                } catch (RuntimeException error) {
                    cancel(player);
                    throw error;
                }
                return;
            }
            int ticks = elapsed(player, session);
            boolean promoted = !session.charging && ticks >= StanceNetwork.HOLD_THRESHOLD;
            if (promoted) {
                session.charging = true;
                session.phase = StanceNetwork.Phase.CHARGING;
                session.phaseStart = session.started + StanceNetwork.HOLD_THRESHOLD;
                ModSounds.play(player.level(), player.blockPosition(), ModSounds.STANCE_CHARGE,
                        SoundSource.PLAYERS, 0.85F, 0.98F + session.level * 0.06F);
                ShieldSpearEvents.stanceCharging(player);
            }
            sync(session, promoted || now(player) % 4 == 0);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onHurt(LivingHurtEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && isCharging(player)) {
            Session session = SESSIONS.get(player.getUUID());
            session.impactSource = Float.isFinite(event.getAmount()) && event.getAmount() > 0 ? event.getSource() : null;
            double reduction = KnightsEdgeConfig.STANCE_CHARGING_DAMAGE_REDUCTION.get();
            // Forge range correction can retain NaN; never propagate it into damage.
            if (!Double.isFinite(reduction) || reduction < 0.0D || reduction > 1.0D) {
                reduction = KnightsEdgeConfig.STANCE_CHARGING_DAMAGE_REDUCTION.getDefault();
            }
            event.setAmount((float) (event.getAmount() * (1.0D - reduction)));
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public void onAcceptedDamage(LivingDamageEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)
                || !isCharging(player)) return;
        Session session = SESSIONS.get(player.getUUID());
        DamageSource impact = session.impactSource;
        session.impactSource = null;
        if (event.isCanceled() || !Float.isFinite(event.getAmount()) || event.getAmount() < 0
                || impact != event.getSource()) return;
        Entity attacker = event.getSource().getEntity();
        Entity direct = event.getSource().getDirectEntity();
        if (direct instanceof Projectile projectile) attacker = projectile.getOwner();
        if (!(attacker instanceof LivingEntity) || attacker == player || attacker.level() != player.level()
                || attacker.isRemoved() || attacker.isSpectator()) return;
        Vec3 direction = attacker.getEyePosition().subtract(player.getEyePosition());
        if (!Double.isFinite(direction.lengthSqr()) || direction.lengthSqr() < 1.0E-8D) return;
        direction = direction.normalize();
        player.setYRot(StanceTimeline.yaw(direction, player.getYRot()));
        player.setXRot((float) -Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, direction.y)))));
        StanceNetwork.sendAim(player, new StanceNetwork.Aim(session.sequence, ++session.aimRevision, now(player),
                player.getId(), player.getUUID(), session.dimension.location(), direction));
        sync(session, true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public void onKnockback(LivingKnockBackEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && isMovementLocked(player)) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onAttack(AttackEntityEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            if (SpearThrustEvents.hasAttackPermit(player, event.getTarget())) return;
            Ledger ledger = LEDGERS.computeIfAbsent(player.getUUID(), ignored -> new Ledger());
            if (blocksWorldAction(player)) {
                event.setCanceled(true);
                return;
            }
            if (stanceLevel(player.getMainHandItem()) > 0 && eligible(player)) {
                Session tap = ledger.tap;
                ledger.tap = null;
                if (tap == null || now(player) > ledger.tapExpires || !valid(player, tap)
                        || !player.canReach(event.getTarget(), 0.0D) || !player.hasLineOfSight(event.getTarget())) {
                    event.setCanceled(true);
                    return;
                }
            }
            ledger.lastAttackTick = now(player);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            if (blocksWorldAction(player)) {
                event.setCanceled(true);
            } else if (!(player.getMainHandItem().getItem() instanceof SpearItem)) {
                LEDGERS.computeIfAbsent(player.getUUID(), ignored -> new Ledger()).lastAttackTick = now(player);
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onBreak(BlockEvent.BreakEvent event) {
        if (event.getPlayer() instanceof ServerPlayer player) {
            if (blocksWorldAction(player)) {
                event.setCanceled(true);
            } else {
                LEDGERS.computeIfAbsent(player.getUUID(), ignored -> new Ledger()).lastAttackTick = now(player);
            }
        }
    }

    private static boolean blocksWorldAction(ServerPlayer player) {
        Session session = SESSIONS.get(player.getUUID());
        if (session != null && !valid(player, session)) cancel(player);
        else if (session != null && session.released && now(player) >= session.end) finish(player, session);
        Ledger ledger = LEDGERS.get(player.getUUID());
        return SESSIONS.containsKey(player.getUUID()) || ledger != null && ledger.lastSkillTick == now(player);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            cancel(player);
        }
    }

    @SubscribeEvent
    public void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            cancel(player);
            LEDGERS.remove(player.getUUID());
        }
    }

    @SubscribeEvent
    public void onDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            cancel(player);
        }
    }

    @SubscribeEvent
    public void onClone(PlayerEvent.Clone event) {
        removeSlowdown(event.getOriginal());
        if (event.getEntity() instanceof ServerPlayer player) {
            cancel(player);
        }
    }

    @SubscribeEvent
    public void onContainer(PlayerContainerEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            cancel(player);
        }
    }

    @SubscribeEvent
    public void onStopping(ServerStoppingEvent event) {
        SESSIONS.values().forEach(session -> removeSlowdown(session.player));
        SESSIONS.clear();
        LEDGERS.clear();
    }

    private static final class Ledger {
        private long sequence;
        private long lastStartTick = Long.MIN_VALUE;
        private long lastAttackTick = Long.MIN_VALUE;
        private long lastSkillTick = Long.MIN_VALUE;
        private Session tap;
        private long tapExpires;
    }

    private static final class Session {
        private final ServerPlayer player;
        private final long sequence;
        private final ItemStack stack;
        private final int slot;
        private final int level;
        private final ResourceKey<Level> dimension;
        private final long started;
        private long lastKeepAlive;
        private boolean charging;
        private boolean released;
        private boolean sweepSoundPlayed;
        private StanceNetwork.Phase phase = StanceNetwork.Phase.PREPARE;
        private long phaseStart;
        private long end = -1;
        private long releaseStart;
        private long lastSweep;
        private int releaseTicks;
        private float damage;
        private float baseYaw;
        private Vec3 facing;
        private long revision;
        private long aimRevision;
        private DamageSource impactSource;
        private final boolean mirrored;
        private final Set<UUID> hit = new HashSet<>();
        private final Map<UUID, Long> retryAt = new HashMap<>();

        private Session(ServerPlayer player, long sequence, long tick) {
            this.player = player;
            this.sequence = sequence;
            this.stack = player.getMainHandItem();
            this.slot = player.getInventory().selected;
            this.level = stanceLevel(stack);
            this.dimension = player.level().dimension();
            this.started = tick;
            this.lastKeepAlive = tick;
            this.phaseStart = tick;
            this.mirrored = player.getMainArm() == HumanoidArm.LEFT;
        }
    }
}
