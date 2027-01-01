package com.sheralle.knightsedge.event;

import com.mojang.logging.LogUtils;
import com.sheralle.knightsedge.KnightsEdge;
import com.sheralle.knightsedge.item.SpearItem;
import com.sheralle.knightsedge.network.SpearThrustNetwork;
import com.sheralle.knightsedge.network.SpearThrustNetwork.*;
import com.sheralle.knightsedge.network.StanceNetwork;
import com.sheralle.knightsedge.registry.ModSounds;
import com.sheralle.knightsedge.util.GeAttackContract;
import com.sheralle.knightsedge.util.GeAttackRuntime;
import com.sheralle.knightsedge.util.GeCombatMath;
import com.sheralle.knightsedge.util.GeCombatTargets;
import com.sheralle.knightsedge.util.SpearAttackStrength;
import com.sheralle.knightsedge.util.SpearThrustPath;
import com.sheralle.knightsedge.util.SpearThrustTiming;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityMountEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.PlayerContainerEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerDestroyItemEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** The sole acceptance/damage authority for ground ordinary spear gestures. */
@Mod.EventBusSubscriber(modid = KnightsEdge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class SpearThrustEvents {
    private static final Map<UUID, Ledger> LEDGERS = new HashMap<>();
    private static final Map<UUID, Session> SESSIONS = new HashMap<>();
    private static final Map<UUID, Long> COOLDOWNS = new HashMap<>();
    private static final Map<UUID, Permit> PERMITS = new HashMap<>();

    private SpearThrustEvents() { }

    private static long now(ServerPlayer player) { return player.serverLevel().getGameTime(); }

    private static boolean groundSpear(Player player) {
        return player.getMainHandItem().getItem() instanceof SpearItem
                && !player.isPassenger() && !player.isFallFlying();
    }

    private static boolean usable(ServerPlayer player) {
        return groundSpear(player) && player.isAlive() && !player.isRemoved() && !player.isSpectator()
                && !player.isSleeping() && !player.noPhysics && player.containerMenu == player.inventoryMenu
                && player.connection != null && player.connection.connection.isConnected()
                && (!player.isUsingItem() || ShieldSpearEvents.allowsStanceWhileUsing(player))
                && !SpearActiveSkillEvents.isSkillExecuting(player)
                && !PhantomFlurryEvents.isExecuting(player)
                && !GeHeavySmashEvents.isExecuting(player);
    }

    public static void handleInput(ServerPlayer player, Input input) {
        if (input.sequence() <= 0) return;
        Ledger ledger = LEDGERS.computeIfAbsent(player.getUUID(), ignored -> new Ledger());
        Session session = SESSIONS.get(player.getUUID());
        if (session != null && (session.player != player || !valid(session))) {
            cancel(session, RejectReason.INVALID_STATE);
            session = null;
        }
        if (input.slot() != player.getInventory().selected || input.slot() < 0 || input.slot() > 8
                || !input.dimension().equals(player.level().dimension().location())) {
            if (session != null && session.sequence == input.sequence()) cancel(session, RejectReason.INVALID_CONTEXT);
            else reject(player, ledger, input, RejectReason.INVALID_CONTEXT);
            return;
        }
        if (session != null && session.sequence == input.sequence()) {
            switch (input.action()) {
                case PRESS -> sync(session);
                case KEEP_ALIVE -> {
                    if (session.phase == Phase.BUFFER || session.phase == Phase.STANCE) {
                        session.heartbeat = now(player);
                        stanceInput(session, StanceNetwork.Action.KEEP_ALIVE);
                    }
                }
                case RELEASE -> release(session);
                case CANCEL -> cancel(session, RejectReason.NONE);
            }
            return;
        }
        if (input.sequence() <= ledger.sequence) {
            reject(player, ledger, input, RejectReason.STALE_SEQUENCE);
            return;
        }
        // RELEASE/CANCEL received before a matching PRESS tombstones that gesture.
        ledger.sequence = input.sequence();
        if (input.action() != Action.PRESS) {
            reject(player, ledger, input, RejectReason.STALE_SEQUENCE);
            return;
        }
        if (!usable(player)) { reject(player, ledger, input, RejectReason.INVALID_STATE); return; }
        if (session != null || StanceEvents.blocksOtherSkills(player) || !ShieldSpearEvents.canBeginOrdinary(player)) {
            reject(player, ledger, input, RejectReason.BUSY); return;
        }
        double delay = player.getCurrentItemAttackStrengthDelay();
        if (!Double.isFinite(delay) || delay <= 0 || delay > Integer.MAX_VALUE - 1) {
            reject(player, ledger, input, RejectReason.INVALID_STATE); return;
        }
        if (now(player) < COOLDOWNS.getOrDefault(player.getUUID(), Long.MIN_VALUE)
                || player.getAttackStrengthScale(0) < 1.0F) {
            reject(player, ledger, input, RejectReason.COOLDOWN); return;
        }
        Session created = new Session(player, input, now(player));
        SESSIONS.put(player.getUUID(), created);
        try {
            if (StanceEvents.stanceLevel(created.stack) > 0) {
                if (!StanceEvents.canStartAuthority(player)) { cancel(created, RejectReason.INVALID_STATE); return; }
                stanceInput(created, StanceNetwork.Action.START);
                StanceEvents.AuthorityView view = StanceEvents.authorityView(player);
                if (view == null || view.sequence() != created.sequence) {
                    cancel(created, RejectReason.BUSY); return;
                }
                sync(created);
            } else beginOrdinary(created, false);
        } catch (RuntimeException error) {
            cancel(created, RejectReason.INVALID_STATE);
            throw error;
        }
    }

    private static void stanceInput(Session session, StanceNetwork.Action action) {
        StanceEvents.handleAuthorityInput(session.player, new StanceNetwork.Input(action, session.sequence,
                session.slot, session.stanceLevel, session.dimension));
    }

    private static void release(Session session) {
        if (session.released || session.start >= 0) return;
        if (!ShieldSpearEvents.canReleaseThrust(session.player)) { cancel(session, RejectReason.COOLDOWN); return; }
        session.released = true;
        session.heartbeat = now(session.player);
        long held = now(session.player) - session.press;
        stanceInput(session, StanceNetwork.Action.RELEASE);
        if (held <= SpearThrustNetwork.TAP_MAX_TICKS) beginOrdinary(session, true);
        else {
            StanceEvents.AuthorityView view = StanceEvents.authorityView(session.player);
            if (view == null || view.sequence() != session.sequence || !view.released()) {
                cancel(session, RejectReason.INVALID_STATE); return;
            }
            session.phase = Phase.STANCE;
            session.end = view.endTick();
            sync(session);
        }
    }

    private static void beginOrdinary(Session session, boolean fromTap) {
        ServerPlayer player = session.player;
        if (!valid(session) || StanceEvents.blocksOtherSkills(player)) {
            cancel(session, RejectReason.INVALID_STATE); return;
        }
        double delay = player.getCurrentItemAttackStrengthDelay();
        boolean ge = GeAttackRuntime.isGeItem(session.stack);
        long shieldWindow = ge ? GeAttackContract.durationTicks() : SpearThrustTiming.window(delay);
        if (!fromTap && !ShieldSpearEvents.beginOrdinary(player, shieldWindow)) {
            cancel(session, RejectReason.COOLDOWN); return;
        }
        ShieldSpearEvents.OrdinaryView shield = ShieldSpearEvents.ordinaryView(player);
        session.variant = ge ? Variant.GE
                : shield != null && shield.shieldHeld()
                ? (shield.firstShieldAttack() ? Variant.SHIELD_FIRST : Variant.SHIELD_THRUST)
                : (player.isCrouching() ? Variant.CROUCH : Variant.STANDING);
        if (session.variant == Variant.SHIELD_FIRST || session.variant == Variant.SHIELD_THRUST)
            session.shield = player.getOffhandItem();
        long window = SpearThrustTiming.actionWindow(delay, session.variant);
        session.start = now(player);
        session.end = session.start + window;
        session.duration = SpearThrustTiming.animationDuration(delay, session.variant);
        session.strike = Math.min(session.end, session.start + SpearThrustTiming.strikeOffset(session.duration, session.variant));
        session.bashStrike = session.variant == Variant.SHIELD_FIRST
                ? (session.strike > session.start + 1L
                ? Math.min(session.strike - 1L, session.start + SpearThrustTiming.shieldBashOffset(session.duration))
                : session.start)
                : -1L;
        session.secondStrike = session.variant == Variant.GE
                ? Math.min(session.end, session.start + GeAttackContract.secondDamageTickOffset())
                : -1L;
        session.phase = Phase.ATTACK;
        if (fromTap && !ShieldSpearEvents.alignOrdinaryEnd(player, session.end)) {
            cancel(session, RejectReason.INVALID_STATE); return;
        }
        COOLDOWNS.put(player.getUUID(), session.end);
        player.resetAttackStrengthTicker();
        if (session.variant == Variant.GE) {
            float pitch = 0.96F + player.getRandom().nextFloat() * 0.08F;
            ModSounds.play(player.level(), player.blockPosition(), ModSounds.GE_HOOK_SWING, SoundSource.PLAYERS, 0.90F, pitch);
            session.swingPlayed = true;
        } else if (session.variant == Variant.SHIELD_FIRST || session.variant == Variant.SHIELD_THRUST) {
            // Restored approved SHIELD_THRUST_MOTION (1.0F) owns shield-thrust motion audio without overlapping a second whoosh.
            session.swingPlayed = true;
        } else {
            // S05 fix: align ordinary spear swing sound to strike - 2 ticks (~100ms pre-impact forward drive) instead of windup start!
            session.swingTick = Math.max(session.start, session.strike - 2L);
            if (now(player) >= session.swingTick) {
                playSpearSwing(session);
            }
        }
        sync(session);
    }

    private static void playSpearSwing(Session session) {
        if (session.swingPlayed || session.variant == Variant.GE) return;
        session.swingPlayed = true;
        ServerPlayer player = session.player;
        float pitch = (session.variant == Variant.SHIELD_FIRST || session.variant == Variant.SHIELD_THRUST ? 1.06F : 0.96F)
                + player.getRandom().nextFloat() * 0.08F;
        ModSounds.play(player.level(), player.blockPosition(), ModSounds.SPEAR_THRUST_SWING, SoundSource.PLAYERS, 0.86F, pitch);
    }

    private static boolean valid(Session session) {
        ServerPlayer player = session.player;
        return usable(player) && player.getMainHandItem() == session.stack && !session.stack.isEmpty()
                && player.getInventory().selected == session.slot
                && player.level().dimension().location().equals(session.dimension)
                && StanceEvents.stanceLevel(session.stack) == session.stanceLevel
                && (session.shield == null || player.getOffhandItem() == session.shield
                && ShieldSpearEvents.allowsStanceWhileUsing(player))
                && now(player) >= session.press;
    }

    private static boolean targetAllowed(ServerPlayer player, LivingEntity target) {
        if (target == player || target.level() != player.level() || !target.isAlive() || target.isRemoved()
                || target.isSpectator() || !target.isAttackable()
                || target.isInvulnerableTo(player.damageSources().playerAttack(player))
                || player.isAlliedTo(target) || target.isAlliedTo(player) || !player.hasLineOfSight(target)) return false;
        if (target instanceof OwnableEntity ownable && ownable.getOwner() != null
                && (ownable.getOwner() == player || player.isAlliedTo(ownable.getOwner()))) return false;
        return !(target instanceof Player other) || player.server.isPvpAllowed()
                && player.canHarmPlayer(other) && !other.getAbilities().invulnerable;
    }

    private static final double SHIELD_BASH_REACH = 3.5D;
    private static final double SHIELD_BASH_MULTIPLIER = 0.5D;

    /** Stage 1 of first shield-thrust (SHIELD_FIRST): close-front shield bash (0.5x, no spear poison, damped KB). */
    private static void shieldBashStrike(Session session) {
        if (session.bashStruck || session.variant != Variant.SHIELD_FIRST || !valid(session)) return;
        session.bashStruck = true;
        ServerPlayer player = session.player;
        double maxDist = Math.min(player.getEntityReach(), SHIELD_BASH_REACH);
        Vec3 forward = player.getLookAngle().multiply(1.0D, 0.0D, 1.0D);
        Vec3 shove = forward.lengthSqr() > 1.0E-6D ? forward.normalize().scale(0.10D) : Vec3.ZERO;
        try {
            LivingEntity bashSoundTarget = null;
            for (SpearThrustPath.Contact contact : SpearThrustPath.targets(player)) {
                if (!valid(session)) break;
                if (contact.distance() > maxDist) break;
                LivingEntity target = contact.target();
                if (!player.canReach(target, 0) || !targetAllowed(player, target)
                        || !session.bashHit.add(target.getUUID())) continue;
                Vec3 preHitVel = target.getDeltaMovement();
                boolean damaged = attackTarget(player, session.stack, target, true, false, SHIELD_BASH_MULTIPLIER);
                if (damaged) {
                    if (bashSoundTarget == null) bashSoundTarget = target;
                    // Damp outward knockback so Stage 2 spear thrust (7 ticks later) connects cleanly!
                    target.setDeltaMovement(preHitVel.x + shove.x, Math.min(preHitVel.y, 0.0D), preHitVel.z + shove.z);
                    target.hurtMarked = true;
                    player.serverLevel().sendParticles(net.minecraft.core.particles.ParticleTypes.CRIT,
                            target.getX(), target.getY() + target.getBbHeight() * 0.55D, target.getZ(),
                            5, 0.22D, 0.22D, 0.22D, 0.08D);
                }
            }
            if (bashSoundTarget != null) {
                float pitch = 0.95F + player.getRandom().nextFloat() * 0.10F;
                ModSounds.play(player.level(), bashSoundTarget.blockPosition(), ModSounds.SHIELD_BASH_IMPACT,
                        SoundSource.PLAYERS, 0.95F, pitch);
            }
        } finally {
            PERMITS.remove(player.getUUID());
            SpearAttackStrength.set(player, now(player) - session.start);
        }
    }

    private static void strike(Session session) {
        if (session.struck || !valid(session)) return;
        session.struck = true;
        session.phase = Phase.THRUST;
        sync(session);
        ServerPlayer player = session.player;
        try {
            boolean firstShieldStrike = session.variant == Variant.SHIELD_FIRST;
            boolean ge = session.variant == Variant.GE;
            if (ge) {
                // Stage 1 (t=0.72s): Ge downward chop across the full GeCombatTargets cone (0.9x * falloff).
                boolean anyHit = false;
                LivingEntity soundTarget = null;
                for (GeCombatTargets.Target contact : GeCombatTargets.targets(player)) {
                    if (!valid(session)) break;
                    LivingEntity target = contact.entity();
                    if (!session.hit.add(target.getUUID())) continue;
                    Vec3 preHitVel = target.getDeltaMovement();
                    boolean damaged = attackGeTarget(player, session.stack, target, true,
                            GeCombatMath.FIRST_STAGE_MULTIPLIER * contact.falloff());
                    if (damaged) {
                        anyHit = true;
                        if (soundTarget == null) soundTarget = target;
                    }
                    // Cancel vanilla outward knockback so Stage 2 hook pull (t=1.00s) reliably connects and pulls in.
                    target.setDeltaMovement(preHitVel.x, Math.min(preHitVel.y, 0.0D), preHitVel.z);
                    target.hurtMarked = true;
                    if (session.geTarget == null) {
                        bindGeTarget(session, target);
                        applyGeMotion(session, now(player));
                    }
                }
                if (anyHit && soundTarget != null) {
                    float hitPitch = 0.90F + player.getRandom().nextFloat() * 0.08F;
                    ModSounds.play(player.level(), soundTarget.blockPosition(), ModSounds.GE_HOOK_HIT,
                            SoundSource.PLAYERS, 0.92F, hitPitch);
                }
            } else {
                // S03 fix: only emit SPEAR_THRUST_HIT on confirmed damage (health+absorption drop), max 1 sound per pierce tick!
                LivingEntity hitSoundTarget = null;
                for (SpearThrustPath.Contact contact : SpearThrustPath.targets(player)) {
                    if (!valid(session)) break;
                    LivingEntity target = contact.target();
                    if ((firstShieldStrike && !player.canReach(target, 0)) || !targetAllowed(player, target)
                            || !session.hit.add(target.getUUID())) continue;
                    // Clear vanilla 10-tick hurt i-frames for targets struck by Stage 1 Shield Bash so Stage 2 Thrust ALWAYS registers!
                    if (firstShieldStrike && session.bashHit.contains(target.getUUID())) {
                        target.invulnerableTime = 0;
                    }
                    boolean damaged = attack(session, target, true);
                    if (damaged && hitSoundTarget == null) hitSoundTarget = target;
                }
                if (hitSoundTarget != null) {
                    float hitPitch = 0.95F + player.getRandom().nextFloat() * 0.10F;
                    ModSounds.play(player.level(), hitSoundTarget.blockPosition(), ModSounds.SPEAR_THRUST_HIT, SoundSource.PLAYERS, 0.88F, hitPitch);
                }
            }
        } finally {
            PERMITS.remove(player.getUUID());
            // Preserve the accepted start-based full ordinary cooldown, including empty/missed pokes.
            SpearAttackStrength.set(player, now(player) - session.start);
        }
        if (SESSIONS.get(player.getUUID()) == session) {
            session.phase = Phase.RECOVER;
            sync(session);
        }
    }

    /** Stage 2 (t=1.00s): Ge explosive hook-yank follow-up across GeCombatTargets cone (0.6x * falloff). */
    private static void secondStrike(Session session) {
        if (session.secondStruck || session.variant != Variant.GE || !valid(session)) return;
        session.secondStruck = true;
        ServerPlayer player = session.player;
        float whooshPitch = 1.16F + player.getRandom().nextFloat() * 0.06F;
        ModSounds.play(player.level(), player.blockPosition(), ModSounds.GE_HOOK_SWING, SoundSource.PLAYERS, 0.72F, whooshPitch);
        try {
            java.util.List<GeCombatTargets.Target> contacts = new java.util.ArrayList<>(GeCombatTargets.targets(player));
            LivingEntity bound = session.geTarget;
            if (bound != null && GeCombatTargets.targetAllowed(player, bound) && player.canReach(bound, 0.5D)) {
                boolean alreadyListed = false;
                for (GeCombatTargets.Target c : contacts) {
                    if (c.entity() == bound) { alreadyListed = true; break; }
                }
                if (!alreadyListed) {
                    contacts.add(0, new GeCombatTargets.Target(bound, 0.85D, player.distanceTo(bound)));
                }
            }
            boolean anyHit = false;
            LivingEntity soundTarget = null;
            for (GeCombatTargets.Target contact : contacts) {
                if (!valid(session)) break;
                LivingEntity target = contact.entity();
                if (!session.secondHit.add(target.getUUID())) continue;
                Vec3 preHitVel = target.getDeltaMovement();
                // Bypass vanilla 10-tick hurt invulnerability so the Stage 2 hook rip (5 ticks after Stage 1) always registers!
                target.invulnerableTime = 0;
                boolean damaged = attackGeTarget(player, session.stack, target, true,
                        GeCombatMath.SECOND_STAGE_MULTIPLIER * contact.falloff());
                if (damaged) {
                    anyHit = true;
                    if (soundTarget == null) soundTarget = target;
                }
                // Keep target pulling inward along the Ge hook trajectory instead of bouncing outward.
                target.setDeltaMovement(preHitVel.x, Math.min(preHitVel.y, 0.0D), preHitVel.z);
                target.hurtMarked = true;
                player.serverLevel().sendParticles(net.minecraft.core.particles.ParticleTypes.CRIT,
                        target.getX(), target.getY() + target.getBbHeight() * 0.55D, target.getZ(),
                        8, 0.28D, 0.28D, 0.28D, 0.14D);
                if (session.geTarget == null) {
                    bindGeTarget(session, target);
                }
            }
            if (anyHit && soundTarget != null) {
                float hitPitch = 1.12F + player.getRandom().nextFloat() * 0.08F;
                ModSounds.play(player.level(), soundTarget.blockPosition(), ModSounds.GE_HOOK_HIT,
                        SoundSource.PLAYERS, 0.96F, hitPitch);
            }
        } finally {
            PERMITS.remove(player.getUUID());
            SpearAttackStrength.set(player, now(player) - session.start);
        }
    }

    private static void bindGeTarget(Session session, LivingEntity target) {
        Vec3 toward = session.player.position().subtract(target.position()).multiply(1, 0, 1);
        if (toward.lengthSqr() < 1.0E-8D) {
            Vec3 look = session.player.getLookAngle().multiply(-1, 0, -1);
            toward = look.lengthSqr() < 1.0E-8D ? new Vec3(0, 0, 1) : look;
        }
        GeAttackContract.HorizontalDirection right = GeAttackContract.rightAtYaw(session.player.getYRot());
        session.geTarget = target;
        session.geToward = toward.normalize();
        session.geRight = new Vec3(right.x(), 0, right.z());
        session.geMotionSeconds = 0;
    }

    private static void applyGeMotion(Session session, long tick) {
        LivingEntity target = session.geTarget;
        if (session.variant != Variant.GE || target == null) return;
        if (!target.isAlive() || target.isRemoved() || target.level() != session.player.level()) {
            session.geTarget = null;
            return;
        }
        double seconds = Math.max(0, Math.min(GeAttackContract.DURATION_SECONDS,
                (tick - session.start) / GeAttackContract.TICKS_PER_SECOND));
        GeAttackContract.Displacement displacement = GeAttackContract.delta(session.geMotionSeconds, seconds);
        session.geMotionSeconds = seconds;
        Vec3 movement = session.geRight.scale(displacement.lateral())
                .add(0, displacement.vertical(), 0)
                .add(session.geToward.scale(displacement.toward()));
        if (movement.lengthSqr() < 1.0E-12D) return;
        target.move(MoverType.PLAYER, movement);
        target.hasImpulse = true;
        target.hurtMarked = true;
        if (target instanceof ServerPlayer movedPlayer)
            movedPlayer.connection.teleport(movedPlayer.getX(), movedPlayer.getY(), movedPlayer.getZ(),
                    movedPlayer.getYRot(), movedPlayer.getXRot());
    }

    private static boolean attack(Session session, LivingEntity target, boolean deferPoison) {
        return attackGeTarget(session.player, session.stack, target, deferPoison, 1.0D);
    }

    public static boolean attackGeTarget(ServerPlayer player, ItemStack stack, LivingEntity target,
                                         boolean deferPoison, double multiplier) {
        return attackTarget(player, stack, target, deferPoison, deferPoison, multiplier);
    }

    private static boolean attackTarget(ServerPlayer player, ItemStack stack, LivingEntity target,
                                        boolean deferPoison, boolean applyDeferredPoison, double multiplier) {
        if (!Double.isFinite(multiplier) || multiplier <= 0.0D) return false;
        float before = target.getHealth() + target.getAbsorptionAmount();
        SpearAttackStrength.set(player, SpearThrustTiming.window(player.getCurrentItemAttackStrengthDelay()));
        Permit permit = new Permit(player, target, deferPoison, multiplier);
        if (PERMITS.putIfAbsent(player.getUUID(), permit) != null)
            throw new IllegalStateException("Nested spear thrust damage");
        try { player.attack(target); }
        finally { PERMITS.remove(player.getUUID(), permit); }
        boolean damaged = target.getHealth() + target.getAbsorptionAmount() < before;
        if (applyDeferredPoison && permit.damageSeen) SpearPoisonEvents.afterSkillDamage(player, target, stack, before);
        return damaged;
    }

    public static boolean isExecuting(Player player) {
        return !player.level().isClientSide() && SESSIONS.containsKey(player.getUUID());
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onHurt(net.minecraftforge.event.entity.living.LivingHurtEvent event) {
        if (!event.getSource().is(DamageTypes.PLAYER_ATTACK)
                || !(event.getSource().getEntity() instanceof ServerPlayer player)
                || event.getSource().getDirectEntity() != player) return;
        Permit permit = PERMITS.get(player.getUUID());
        if (permit == null || permit.target != event.getEntity() || permit.multiplier == 1.0D) return;
        float scaled = (float) (event.getAmount() * permit.multiplier);
        if (Float.isFinite(scaled) && scaled >= 0.0F) event.setAmount(scaled);
    }

    public static boolean hasAttackPermit(ServerPlayer player, Entity target) {
        Permit permit = PERMITS.get(player.getUUID());
        return permit != null && permit.player == player && permit.target == target;
    }

    public static boolean defersPoison(ServerPlayer player, LivingEntity target) {
        Permit permit = PERMITS.get(player.getUUID());
        return permit != null && permit.target == target && permit.deferPoison;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onAttack(AttackEntityEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !groundSpear(player)) return;
        Permit permit = PERMITS.get(player.getUUID());
        if (permit == null || permit.target != event.getTarget() || permit.attackSeen) event.setCanceled(true);
        else permit.attackSeen = true;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onDamage(LivingAttackEvent event) {
        if (!event.getSource().is(DamageTypes.PLAYER_ATTACK)
                || !(event.getSource().getEntity() instanceof ServerPlayer player)
                || event.getSource().getDirectEntity() != player || !groundSpear(player)) return;
        Permit permit = PERMITS.get(player.getUUID());
        if (permit == null || permit.target != event.getEntity() || !permit.attackSeen || permit.damageSeen)
            event.setCanceled(true);
        else permit.damageSeen = true;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void tick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)) return;
        Session session = SESSIONS.get(player.getUUID());
        if (session == null) return;
        try {
            if (session.player != player || !valid(session)) { cancel(session, RejectReason.INVALID_STATE); return; }
            long tick = now(player);
            if (session.start >= 0) {
                if (!session.swingPlayed && session.swingTick >= 0 && tick >= session.swingTick) {
                    playSpearSwing(session);
                }
                if (!session.bashStruck && session.bashStrike >= 0 && tick >= session.bashStrike) {
                    shieldBashStrike(session);
                    if (SESSIONS.get(player.getUUID()) != session) return;
                }
                if (!session.struck && tick >= session.strike) strike(session);
                if (SESSIONS.get(player.getUUID()) != session) return;
                if (session.struck && session.variant == Variant.GE) {
                    if (!session.secondStruck && session.secondStrike >= 0 && tick >= session.secondStrike) {
                        secondStrike(session);
                        if (SESSIONS.get(player.getUUID()) != session) return;
                    }
                    applyGeMotion(session, tick);
                }
                if (tick >= session.end) finish(session);
                else if (tick % 5 == 0) sync(session);
            } else {
                StanceEvents.AuthorityView view = StanceEvents.authorityView(player);
                if (session.released && view != null && view.released() && tick >= view.endTick()) {
                    session.end = view.endTick(); finish(session); return;
                }
                if (view == null || view.sequence() != session.sequence) {
                    if (session.released && session.end >= 0 && tick >= session.end) finish(session);
                    else cancel(session, RejectReason.INVALID_STATE);
                    return;
                }
                if (!session.released && tick - session.heartbeat > SpearThrustNetwork.HEARTBEAT_TIMEOUT_TICKS) {
                    cancel(session, RejectReason.TIMEOUT); return;
                }
                if (!session.released && tick - session.press > SpearThrustNetwork.TAP_MAX_TICKS
                        && session.phase == Phase.BUFFER) {
                    session.phase = Phase.STANCE; sync(session);
                } else if (tick % 5 == 0) sync(session);
            }
        } catch (RuntimeException error) {
            cancel(session, RejectReason.INVALID_STATE);
            throw error;
        }
    }

    private static void finish(Session session) {
        if (!SESSIONS.remove(session.player.getUUID(), session)) return;
        session.geTarget = null;
        session.phase = Phase.END;
        sync(session);
    }

    private static void cancel(Session session, RejectReason reason) {
        if (!SESSIONS.remove(session.player.getUUID(), session)) return;
        session.geTarget = null;
        session.reason = reason;
        session.phase = Phase.CANCEL;
        try {
            if (session.start < 0) StanceEvents.cancel(session.player);
            else ShieldSpearEvents.cancelOrdinary(session.player);
        } finally { sync(session); }
    }

    private static void sync(Session session) {
        ServerPlayer player = session.player;
        boolean terminal = session.phase == Phase.END || session.phase == Phase.CANCEL;
        Status status = new Status(session.sequence, ++session.revision, session.phase, session.reason,
                player.getId(), player.getUUID(), session.dimension, session.slot, session.press,
                session.start, session.strike, session.end,
                COOLDOWNS.getOrDefault(player.getUUID(), -1L), now(player), session.variant,
                session.variant == Variant.SHIELD_FIRST, session.duration);
        session.viewers.add(player.getUUID());
        for (ServerPlayer viewer : player.serverLevel().players()) {
            if (viewer.distanceToSqr(player) <= 32 * 32) session.viewers.add(viewer.getUUID());
        }
        for (UUID id : session.viewers) {
            ServerPlayer viewer = player.server.getPlayerList().getPlayer(id);
            if (viewer == null || !terminal && viewer != player && (viewer.level() != player.level()
                    || viewer.distanceToSqr(player) > 32 * 32)) continue;
            try { SpearThrustNetwork.sendStatus(viewer, status); }
            catch (RuntimeException error) { LogUtils.getLogger().warn("Spear thrust sync failed for {}", id, error); }
        }
    }

    private static void reject(ServerPlayer player, Ledger ledger, Input input, RejectReason reason) {
        ledger.sequence = Math.max(ledger.sequence, input.sequence());
        SpearThrustNetwork.sendStatus(player, new Status(input.sequence(), ++ledger.revision, Phase.REJECT,
                reason, player.getId(), player.getUUID(), player.level().dimension().location(),
                player.getInventory().selected, now(player), -1, -1, -1,
                COOLDOWNS.getOrDefault(player.getUUID(), -1L), now(player), Variant.STANDING, false, 0));
    }

    private static void invalidate(ServerPlayer player) {
        Session session = SESSIONS.get(player.getUUID());
        if (session != null) cancel(session, RejectReason.INVALID_STATE);
    }

    @SubscribeEvent public static void death(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) invalidate(player);
    }
    @SubscribeEvent public static void menu(PlayerContainerEvent.Open event) {
        if (event.getEntity() instanceof ServerPlayer player) invalidate(player);
    }
    @SubscribeEvent public static void dimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) invalidate(player);
    }
    @SubscribeEvent public static void clone(PlayerEvent.Clone event) {
        if (event.getEntity() instanceof ServerPlayer player) invalidate(player);
    }
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void mount(EntityMountEvent event) {
        if (event.isMounting() && event.getEntityMounting() instanceof ServerPlayer player) invalidate(player);
    }
    @SubscribeEvent public static void destroyed(PlayerDestroyItemEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        Session session = SESSIONS.get(player.getUUID());
        if (session != null && (event.getOriginal() == session.stack || event.getOriginal() == session.shield
                || !valid(session))) invalidate(player);
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            try { invalidate(player); }
            finally { LEDGERS.remove(player.getUUID()); PERMITS.remove(player.getUUID()); }
        }
    }
    @SubscribeEvent public static void stopping(ServerStoppingEvent event) {
        try {
            for (Session session : java.util.List.copyOf(SESSIONS.values())) {
                try { cancel(session, RejectReason.INVALID_STATE); }
                catch (RuntimeException error) { LogUtils.getLogger().warn("Thrust shutdown cleanup failed", error); }
            }
        } finally { SESSIONS.clear(); LEDGERS.clear(); PERMITS.clear(); COOLDOWNS.clear(); }
    }

    private static final class Ledger { long sequence; long revision; }

    private static final class Permit {
        final ServerPlayer player;
        final LivingEntity target;
        final boolean deferPoison;
        final double multiplier;
        boolean attackSeen;
        boolean damageSeen;
        Permit(ServerPlayer player, LivingEntity target, boolean deferPoison, double multiplier) {
            this.player = player; this.target = target; this.deferPoison = deferPoison; this.multiplier = multiplier;
        }
    }

    private static final class Session {
        final ServerPlayer player;
        final ItemStack stack;
        ItemStack shield;
        final long sequence;
        final int slot;
        final int stanceLevel;
        final ResourceLocation dimension;
        final long press;
        final Set<UUID> viewers = new HashSet<>();
        final Set<UUID> bashHit = new HashSet<>();
        final Set<UUID> hit = new HashSet<>();
        final Set<UUID> secondHit = new HashSet<>();
        long revision;
        long heartbeat;
        long start = -1;
        long swingTick = -1;
        long bashStrike = -1;
        long strike = -1;
        long secondStrike = -1;
        long end = -1;
        double duration;
        boolean released;
        boolean swingPlayed;
        boolean bashStruck;
        boolean struck;
        boolean secondStruck;
        LivingEntity geTarget;
        Vec3 geRight = Vec3.ZERO;
        Vec3 geToward = Vec3.ZERO;
        double geMotionSeconds;
        Phase phase = Phase.BUFFER;
        Variant variant = Variant.STANDING;
        RejectReason reason = RejectReason.NONE;
        Session(ServerPlayer player, Input input, long tick) {
            this.player = player; stack = player.getMainHandItem(); sequence = input.sequence();
            slot = input.slot(); stanceLevel = StanceEvents.stanceLevel(stack); dimension = input.dimension();
            press = heartbeat = tick;
        }
    }
}
