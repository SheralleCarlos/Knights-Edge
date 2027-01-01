package com.sheralle.knightsedge.event;

import com.mojang.logging.LogUtils;
import com.sheralle.knightsedge.damage.ActiveSkillDamageTypes;
import com.sheralle.knightsedge.item.GeItem;
import com.sheralle.knightsedge.item.SpearItem;
import com.sheralle.knightsedge.network.PhalanxNetwork;
import com.sheralle.knightsedge.network.MountedChargeNetwork;
import com.sheralle.knightsedge.registry.ModSounds;
import net.minecraft.sounds.SoundSource;
import com.sheralle.knightsedge.util.PlayerMotionTracker;
import com.sheralle.knightsedge.util.SpearCombatMath;
import com.sheralle.knightsedge.util.SpearChargeControl;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.horse.Horse;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.AbstractCauldronBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.ForgeMod;
import net.minecraftforge.common.ToolActions;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.EntityMountEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.slf4j.Logger;

import java.util.HashMap;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

import static com.sheralle.knightsedge.util.SpearSkillParameters.*;

/** Register ONE instance on the Forge bus after ordinary-damage exclusions are integrated. */
public final class SpearActiveSkillEvents {
    private static final Logger LOGGER = LogUtils.getLogger();
    // Conservative observation boundary, not extra charge distance or a movement allowance.
    private static final double MAX_NATURAL_SAMPLE_DISTANCE = 1.0D;
    private static final Set<UUID> ACTIVE_SKILLS = new HashSet<>();
    private static SpearActiveSkillEvents instance;
    private static long nextChargeSequence;
    private final Predicate<ServerPlayer> stateAllowsSkill;
    private final ToIntFunction<ItemStack> balanceLevel;
    private final Map<UUID, Long> readyAt = new HashMap<>();
    private final Map<UUID, Long> cauldronInteractionAt = new HashMap<>();
    private final Map<UUID, Charge> charges = new HashMap<>();
    private final Map<UUID, PhalanxSession> phalanxes = new HashMap<>();
    private final Map<UUID, Long> lastSequences = new HashMap<>();
    private final Map<UUID, SpearChargeControl.VehicleGate> vehicleGates = new HashMap<>();
    private final Map<UUID, DisabledShield> disabledShields = new HashMap<>();
    private final PlayerMotionTracker motion = new PlayerMotionTracker(MOTION_HISTORY_TICKS);
    private long clock;

    /** stateAllowsSkill must reject stance charging/releasing; no permissive default. */
    public SpearActiveSkillEvents(Predicate<ServerPlayer> stateAllowsSkill,
                                  ToIntFunction<ItemStack> balanceLevel) {
        this.stateAllowsSkill = Objects.requireNonNull(stateAllowsSkill);
        this.balanceLevel = Objects.requireNonNull(balanceLevel);
        instance = this;
        PhalanxNetwork.setServerReceiver(this::handlePhalanxInput);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        activate(event);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        activate(event);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public void onEntityInteractSpecific(PlayerInteractEvent.EntityInteractSpecific event) {
        activate(event);
    }

    // Observe only. Never cancel block use, refill, or the existing tempering animation.
    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getEntity() instanceof ServerPlayer player && event.getHand() == InteractionHand.MAIN_HAND
                && isCauldron(player.serverLevel(), event.getPos())) {
            cauldronInteractionAt.put(player.getUUID(), clock);
            endPhalanx(player.getUUID());
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onAttack(AttackEntityEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && phalanxes.containsKey(player.getUUID())) {
            PhalanxSession session = phalanxes.get(player.getUUID());
            if (validPhalanx(session)) event.setCanceled(true);
            else endPhalanx(player.getUUID());
        }
    }

    private void handlePhalanxInput(ServerPlayer player, PhalanxNetwork.Input input) {
        UUID id = player.getUUID();
        long seq = input.sequence();
        if (seq < 0) return;
        PhalanxSession session = phalanxes.get(id);
        if (session != null && !validPhalanx(session)) {
            endPhalanx(id);
            session = null;
        }
        if (input.action() == PhalanxNetwork.Action.RELEASE || input.action() == PhalanxNetwork.Action.CANCEL) {
            if (input.slot() != player.getInventory().selected
                    || !input.dimension().equals(player.level().dimension().location())) return;
            lastSequences.merge(id, seq, Math::max);
            if (session != null && session.sequence == seq) {
                // A client stop hint cannot bypass the authoritative recovery or start CD early.
                // Real invalid states were already canceled above and by lifecycle callbacks.
                recoverPhalanx(session);
            }
            return;
        }
        if (input.action() == PhalanxNetwork.Action.KEEP_ALIVE) {
            if (session != null && session.sequence == seq) {
                if (validPhalanx(session) && input.slot() == session.slot
                        && input.dimension().equals(session.level.dimension().location())) {
                    session.lastHeartbeat = clock;
                } else endPhalanx(id);
            }
            return;
        }
        if (session != null && session.sequence == seq) {
            if (input.slot() == session.slot && input.dimension().equals(session.level.dimension().location())) {
                syncPhalanx(session, phase(session));
            }
            else endPhalanx(id);
            return;
        }
        long previous = lastSequences.getOrDefault(id, -1L);
        lastSequences.merge(id, seq, Math::max);
        ItemStack stack = player.getMainHandItem();
        if (seq <= previous || session != null || charges.containsKey(id) || player.isPassenger()
                || input.slot() < 0 || input.slot() > 8 || input.slot() != player.getInventory().selected
                || !input.dimension().equals(player.level().dimension().location())
                || !validPlayer(player, stack) || cauldronReserved(player) || remainingCooldownTicks(player) > 0) {
            long now = player.serverLevel().getGameTime();
            PhalanxNetwork.sendStatus(player, new PhalanxNetwork.Status(seq, PhalanxNetwork.Phase.REJECT,
                    0, player.getId(), id, player.level().dimension().location(), 1, now, now, now, now));
            return;
        }
        session = new PhalanxSession(player, stack, seq, clock);
        session.balance = balanceLevel.applyAsInt(stack);
        phalanxes.put(id, session);
        ACTIVE_SKILLS.add(id);
        try {
            syncPhalanx(session, PhalanxNetwork.Phase.START);
            phalanxFeedback(player, horizontalFacing(player));
        } catch (RuntimeException exception) {
            endPhalanx(id);
            throw exception;
        }
    }

    private boolean cauldronReserved(ServerPlayer player) {
        return cauldronInteractionAt.getOrDefault(player.getUUID(), Long.MIN_VALUE) >= clock - 1
                || lookingAtCauldron(player);
    }

    private boolean validPhalanx(PhalanxSession session) {
        return phalanxes.get(session.player.getUUID()) == session
                && validPlayer(session.player, session.stack) && !session.player.isPassenger()
                && ItemStack.matches(session.stack, session.stackSnapshot)
                && session.player.level() == session.level
                && session.player.getInventory().selected == session.slot
                && (session.recovering || clock - session.lastHeartbeat < PhalanxNetwork.HEARTBEAT_TIMEOUT_TICKS)
                && !cauldronReserved(session.player);
    }

    private PhalanxNetwork.Phase phase(PhalanxSession session) {
        if (session.recovering) return PhalanxNetwork.Phase.RECOVER;
        return session.level.getGameTime() - session.startedGameTick >= PhalanxNetwork.TOTAL_STARTUP_TICKS
                ? PhalanxNetwork.Phase.HOLD : PhalanxNetwork.Phase.START;
    }

    private void syncPhalanx(PhalanxSession session, PhalanxNetwork.Phase phase) {
        long now = session.level.getGameTime();
        boolean terminal = phase == PhalanxNetwork.Phase.END || phase == PhalanxNetwork.Phase.CANCEL;
        long phaseStart = terminal ? now : session.recovering ? session.recoveryStartGameTick
                : phase == PhalanxNetwork.Phase.HOLD
                ? session.startedGameTick + PhalanxNetwork.TOTAL_STARTUP_TICKS : session.startedGameTick;
        PhalanxNetwork.Status status = new PhalanxNetwork.Status(session.sequence, phase,
                (int) Math.min(Integer.MAX_VALUE, Math.max(0L, now - session.startedGameTick)), session.entityId,
                session.player.getUUID(), session.level.dimension().location(), ++session.revision,
                session.startedGameTick, phaseStart,
                terminal ? now : session.recovering ? session.recoveryStartGameTick + PhalanxNetwork.RECOVERY_TICKS : -1,
                now);
        session.viewers.add(session.player.getUUID());
        for (ServerPlayer viewer : session.level.players()) {
            if (viewer.distanceToSqr(session.player) <= PhalanxNetwork.VISUAL_RADIUS * PhalanxNetwork.VISUAL_RADIUS) {
                session.viewers.add(viewer.getUUID());
            }
        }
        for (UUID viewerId : session.viewers) {
            ServerPlayer viewer = session.player.server.getPlayerList().getPlayer(viewerId);
            if (viewer != null && (phase == PhalanxNetwork.Phase.END || phase == PhalanxNetwork.Phase.CANCEL || viewer == session.player
                    || viewer.level() == session.level && viewer.distanceToSqr(session.player)
                    <= PhalanxNetwork.VISUAL_RADIUS * PhalanxNetwork.VISUAL_RADIUS)) {
                try {
                    PhalanxNetwork.sendStatus(viewer, status);
                } catch (RuntimeException exception) {
                    // A disconnected/broken recipient must not strand other viewers or server state.
                    LOGGER.warn("Phalanx status delivery failed | viewer={} | phase={}", viewerId, phase, exception);
                }
            }
        }
    }

    private void endPhalanx(UUID id) {
        endPhalanx(id, PhalanxNetwork.Phase.CANCEL);
    }

    private void recoverPhalanx(PhalanxSession session) {
        if (session.recovering) return;
        session.recovering = true;
        session.recoveryStartGameTick = session.level.getGameTime();
        syncPhalanx(session, PhalanxNetwork.Phase.RECOVER);
    }

    private void endPhalanx(UUID id, PhalanxNetwork.Phase terminal) {
        PhalanxSession session = phalanxes.remove(id);
        if (session == null) return;
        readyAt.put(id, clock + phalanxCooldownTicks(session.balance));
        if (!charges.containsKey(id)) ACTIVE_SKILLS.remove(id);
        try {
            syncPhalanx(session, terminal);
        } finally {
            session.hit.clear();
            session.retryAt.clear();
            session.viewers.clear();
        }
    }

    private void activate(PlayerInteractEvent event) {
        // Entity callbacks must run first; only their vanilla PASS fallback reaches item use.
        if (!(event instanceof PlayerInteractEvent.RightClickItem)) return;
        Item item = event.getEntity().getMainHandItem().getItem();
        if (event.getHand() != InteractionHand.MAIN_HAND
                || !(item instanceof SpearItem && !(item instanceof GeItem))) {
            return;
        }
        LOGGER.debug("Spear skill entry | side={} | player={} | event={} | canceled={}",
                event.getLevel().isClientSide() ? "client" : "server", event.getEntity().getUUID(),
                event.getClass().getSimpleName(), event.isCanceled());
        if (event.isCanceled()) return;
        if (ShieldSpearEvents.groundShieldPriority(event.getEntity())) return;
        if (SpearUseRestrictionEvents.blocksSkill(event.getEntity())) return;
        if (event.getLevel().isClientSide()) {
            Player player = event.getEntity();
            if (player.isAlive() && !player.isSpectator() && !lookingAtCauldron(player)) {
                // Forge's useItem predictive action STILL returns/sends its use-item packet.
                // Consume only the gesture, not a predicted skill: no offhand shield/food fallback.
                event.setCancellationResult(InteractionResult.CONSUME);
                event.setCanceled(true);
                LOGGER.debug("Spear skill client gesture consumed | player={} | event={}",
                        player.getUUID(), event.getClass().getSimpleName());
            }
            return;
        }
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        ItemStack stack = player.getMainHandItem();
        String blocked = playerBlockReason(player, stack);
        if (blocked != null || event.getItemStack() != stack) {
            LOGGER.debug("Spear skill rejected | player={} | reason={}", player.getUUID(),
                    blocked != null ? blocked : "event_stack_changed");
            return;
        }
        if (cauldronInteractionAt.getOrDefault(player.getUUID(), Long.MIN_VALUE) >= clock - 1
                || lookingAtCauldron(player)) {
            endPhalanx(player.getUUID());
            LOGGER.debug("Spear skill rejected | player={} | reason=cauldron_use_reserved", player.getUUID());
            return;
        }
        // Ground creation belongs exclusively to PhalanxNetwork.START, never vanilla repeats.
        if (!player.isPassenger()) {
            event.setCancellationResult(InteractionResult.CONSUME);
            event.setCanceled(true);
            return;
        }
        // Consume redundant specific/entity/item fallbacks without starting another skill.
        if (charges.containsKey(player.getUUID()) || phalanxes.containsKey(player.getUUID())) {
            consume(event);
            return;
        }
        if (remainingCooldownTicks(player) > 0) {
            LOGGER.debug("Spear skill rejected | player={} | reason=cooldown | remaining={}",
                    player.getUUID(), remainingCooldownTicks(player));
            consume(event);
            return;
        }
        Vec3 direction = horizontalFacing(player);
        int cooldown = cooldownTicks(balanceLevel.applyAsInt(stack));
        Entity mount = player.getVehicle();
        if (mount != null) {
            if (mount.getControllingPassenger() != player || mount.isPassenger()) {
                consume(event);
                LOGGER.debug("Spear charge skipped | player={} | mount={} | reason=requires_direct_steering",
                        player.getUUID(), mount.getUUID());
                return;
            }
            if (!mount.isAlive() || mount.noPhysics) {
                return;
            }
            direction = horizontalFacing(mount);
            SpearChargeControl.VehicleGate gate = ensureVehicleGate(player);
            if (!gate.ready()) {
                consume(event);
                LOGGER.debug("Spear charge skipped | player={} | mount={} | reason=vehicle_gate_not_ready",
                        player.getUUID(), mount.getUUID());
                return;
            }
            Charge charge = new Charge(player, stack, mount, direction, gate, ++nextChargeSequence);
            charge.cooldown = cooldown;
            charges.put(player.getUUID(), charge);
            try {
                if (!(mount instanceof Horse)) acquireChargeControl(charge);
                syncCharge(charge);
            } catch (RuntimeException exception) {
                cancelCharge(player.getUUID());
                throw exception;
            }
        }
        ACTIVE_SKILLS.add(player.getUUID());
        consume(event);
        LOGGER.debug("Spear skill accepted | player={} | skill={} | cooldown={}",
                player.getUUID(), mount == null ? "phalanx" : "charge", cooldown);
    }

    public int remainingCooldownTicks(ServerPlayer player) {
        return (int) Math.max(0L, readyAt.getOrDefault(player.getUUID(), clock) - clock);
    }

    /** Server-side D05 guard; covers held phalanx and every charge tick. */
    public static boolean isSkillExecuting(Player player) {
        return !player.level().isClientSide() && ACTIVE_SKILLS.contains(player.getUUID());
    }

    /** Cleanly ends an active ground Phalanx brace when RLMB upgrades directly into Phantom Flurry. */
    public static void cancelPhalanxForFlurry(ServerPlayer player) {
        if (instance == null || player == null) return;
        PhalanxSession session = instance.phalanxes.get(player.getUUID());
        if (session != null) {
            instance.endPhalanx(player.getUUID(), PhalanxNetwork.Phase.END);
        }
    }

    /** Read-only charge state snapshot; null when no charge is executing. */
    public ChargeSnapshot getChargeSnapshot(Player player) {
        Charge charge = charges.get(player.getUUID());
        return charge == null ? null : new ChargeSnapshot(charge.ticks, charge.travelled,
                Math.max(0.0D, CHARGE_DISTANCE - charge.travelled), charge.naturalTravelled,
                charge.finishing, charge.speedLease != null && charge.speedLease.hasAttributeControl());
    }

    public record ChargeSnapshot(int movementTicks, double travelled, double remaining,
                                 double naturalTravelled, boolean settling, boolean attributeControl) { }

    private SpearChargeControl.VehicleGate ensureVehicleGate(ServerPlayer player) {
        SpearChargeControl.VehicleGate gate = vehicleGates.get(player.getUUID());
        if (gate == null || !gate.isFor(player)) {
            if (gate != null) gate.close();
            gate = new SpearChargeControl.VehicleGate(player);
            vehicleGates.put(player.getUUID(), gate);
        }
        return gate;
    }

    @SubscribeEvent
    public void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) ensureVehicleGate(player);
    }

    private boolean validPlayer(ServerPlayer player, ItemStack originalStack) {
        return playerBlockReason(player, originalStack) == null;
    }

    private String playerBlockReason(ServerPlayer player, ItemStack originalStack) {
        if (ShieldSpearEvents.groundShieldPriority(player)) return "ground_shield_priority";
        if (!player.isAlive() || player.isRemoved()) return "not_alive";
        if (player.isFallFlying()) return "fall_flying";
        if (player.isPassenger() && !SpearUseRestrictionEvents.allowedChargeMount(player.getVehicle())) {
            return "unsupported_charge_mount";
        }
        if (player.isSpectator()) return "spectator";
        if (player.isSleeping()) return "sleeping";
        if (player.isUsingItem()) return "using_item";
        if (player.connection == null || !player.connection.connection.isConnected()) return "disconnected";
        if (player.containerMenu != player.inventoryMenu) return "container_open";
        if (player.noPhysics) return "no_physics";
        if (player.getMainHandItem() != originalStack) return "main_hand_changed";
        if (originalStack.isEmpty() || !(originalStack.getItem() instanceof SpearItem)) return "not_spear";
        return stateAllowsSkill.test(player) ? null : "stance_guard";
    }

    private static Vec3 horizontalFacing(Entity entity) {
        Vec3 facing = SpearCombatMath.normalizeHorizontal(entity.getLookAngle());
        // Looking straight up/down still has a valid yaw for a horizontal spear skill.
        return facing.lengthSqr() > EPSILON ? facing : Vec3.directionFromRotation(0.0F, entity.getYRot());
    }

    private static void consume(PlayerInteractEvent event) {
        event.setCancellationResult(InteractionResult.CONSUME);
        event.setCanceled(true);
    }

    private static boolean isCauldron(ServerLevel level, BlockPos pos) {
        return level.getBlockState(pos).getBlock() instanceof AbstractCauldronBlock
                || PoisonCauldronEvents.isPoisonCauldron(level, pos);
    }

    private static boolean lookingAtCauldron(Player player) {
        Vec3 eye = player.getEyePosition();
        double reach = player.getAttributeValue(ForgeMod.BLOCK_REACH.get());
        BlockHitResult hit = player.level().clip(new ClipContext(eye,
                eye.add(player.getLookAngle().scale(reach)), ClipContext.Block.OUTLINE,
                ClipContext.Fluid.NONE, player));
        return hit.getType() == HitResult.Type.BLOCK
                && (player.level().getBlockState(hit.getBlockPos()).getBlock() instanceof AbstractCauldronBlock
                || player instanceof ServerPlayer serverPlayer
                && PoisonCauldronEvents.isPoisonCauldron(serverPlayer.serverLevel(), hit.getBlockPos()));
    }

    private static void phalanxFeedback(ServerPlayer player, Vec3 forward) {
        ServerLevel level = player.serverLevel();
        ModSounds.play(level, player.blockPosition(), ModSounds.SPEAR_PHALANX_BRACE, SoundSource.PLAYERS,
                0.86F, 0.96F + player.getRandom().nextFloat() * 0.08F);
    }

    private static void chargeFeedback(ServerLevel level, Entity mount) {
        // Audio feedback only (zero vanilla dust/cloud particles; 3D speed/inertia VFX rendered client-side).
        ModSounds.play(level, mount.blockPosition(), ModSounds.SPEAR_MOUNT_CHARGE, SoundSource.PLAYERS,
                1.0F, 0.96F + level.getRandom().nextFloat() * 0.08F);
    }

    private static boolean eligible(ServerPlayer player, LivingEntity target, DamageSource source) {
        if (target == player || !target.isAlive() || target.isSpectator() || target.isInvulnerableTo(source)
                || target.getRootVehicle() == player.getRootVehicle()
                || player.isAlliedTo(target) || target.isAlliedTo(player) || !player.hasLineOfSight(target)) {
            return false;
        }
        if (target instanceof OwnableEntity ownable && ownable.getOwner() != null
                && (ownable.getOwner() == player || player.isAlliedTo(ownable.getOwner()))) {
            return false;
        }
        return !(target instanceof Player other) || (player.server.isPvpAllowed() && player.canHarmPlayer(other)
                && !other.getAbilities().invulnerable);
    }

    private void phalanx(PhalanxSession session) {
        ServerPlayer player = session.player;
        Vec3 forward = horizontalFacing(player);
        Vec3 origin = player.position();
        Vec3 right = new Vec3(-forward.z, 0.0D, forward.x);
        AABB search = new AABB(origin, origin.add(forward.scale(PHALANX_REACH)))
                .inflate(PROVISIONAL_PHALANX_WIDTH / 2.0D, 0.0D, PROVISIONAL_PHALANX_WIDTH / 2.0D)
                .expandTowards(0.0D, PROVISIONAL_PHALANX_HEIGHT, 0.0D);
        DamageSource source = ActiveSkillDamageTypes.phalanx(player);
        for (LivingEntity target : player.level().getEntitiesOfClass(LivingEntity.class, search)) {
            if (!validPhalanx(session)) {
                break;
            }
            Vec3 offset = target.position().subtract(origin);
            double halfBb = target.getBbWidth() * 0.5D;
            double fwd = offset.dot(forward);
            double side = Math.abs(offset.dot(right));
            boolean inRegion = isInPhalanxHorizontalRegion(fwd, Math.max(0.0D, side - halfBb))
                    || (fwd >= -halfBb && fwd <= PHALANX_REACH + halfBb && side <= PROVISIONAL_PHALANX_WIDTH * 0.5D + halfBb);
            if (!inRegion
                    || !eligible(player, target, source) || session.hit.contains(target.getUUID())
                    || session.retryAt.getOrDefault(target.getUUID(), 0L) > clock) {
                continue;
            }
            session.retryAt.put(target.getUUID(), clock + PhalanxNetwork.FAILED_RETRY_TICKS);
            // Avoid repeated vanilla shield wear on attempts that cannot reduce health.
            if (target.isDamageSourceBlocked(source)) continue;
            // Resolve motion for EACH target at impact; never reuse an ordinary-attack context.
            Vec3 playerMotion = motion.getBestRecentMotion(player, player.level().getGameTime());
            Vec3 targetMotion = target instanceof Player targetPlayer
                    ? motion.getBestRecentMotion(targetPlayer, target.level().getGameTime())
                    : SpearCombatMath.computeMotion3D(target);
            Vec3 attackDir = SpearCombatMath.computeAttackLineDirection(
                    player.getEyePosition(), target.getBoundingBox().getCenter(), forward);
            double relative = SpearCombatMath.computeRelativeSpeed3D(attackDir, playerMotion, targetMotion);
            double kinetic = SpearCombatMath.computeKineticMultiplier(relative);
            float damage = (float) (player.getAttributeValue(Attributes.ATTACK_DAMAGE)
                    * kinetic * PHALANX_DAMAGE_RATIO);
            float before = target.getHealth() + target.getAbsorptionAmount();
            if (Float.isFinite(damage) && damage > 0.0F && target.hurt(source, damage)
                    && target.getHealth() + target.getAbsorptionAmount() < before) {
                session.hit.add(target.getUUID());
                // S06 fix: dedicated impact sound on confirmed Phalanx hit.
                ModSounds.play(player.level(), target.blockPosition(), ModSounds.SPEAR_THRUST_HIT,
                        SoundSource.PLAYERS, 0.86F, 0.94F + player.getRandom().nextFloat() * 0.08F);
                SpearCombatEvents.recordKineticFeedback(player, (float) (player.getAttributeValue(Attributes.ATTACK_DAMAGE)
                        * PHALANX_DAMAGE_RATIO), damage, kinetic, relative);
                session.retryAt.remove(target.getUUID());
                if (validPhalanx(session)) {
                    int spent = SpearPoisonEvents.afterSkillDamage(player, target, session.stack, before);
                    // Accept only our own load debit, not unrelated NBT/cauldron changes.
                    if (spent > 0 && session.stackSnapshot.getItem() instanceof SpearItem spear) {
                        spear.consumePoison(session.stackSnapshot, spent);
                    }
                }
                LOGGER.debug("Spear phalanx hit | player={} | target={} | kinetic={} | requestedDamage={}",
                        player.getUUID(), target.getUUID(), kinetic, damage);
                target.knockback(PROVISIONAL_PHALANX_KNOCKBACK, -forward.x, -forward.z);
                target.hurtMarked = true;
            }
        }
    }

    // Accepted final damage, before synchronous death: preserve score/XP/mob retaliation.
    // Integration MUST exclude this type from undead repair's getKillCredit fallback.
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onSkillDamage(LivingDamageEvent event) {
        ServerPlayer owner = ActiveSkillDamageTypes.creditOwner(event.getSource());
        if (!event.isCanceled() && event.getAmount() > 0.0F && owner != null
                && !event.getEntity().level().isClientSide()) {
            event.getEntity().setLastHurtByPlayer(owner);
            event.getEntity().setLastHurtByMob(owner);
        }
    }

    @SubscribeEvent
    public void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase == TickEvent.Phase.END && event.player instanceof ServerPlayer) {
            motion.record(event.player, event.player.level().getGameTime());
        }
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.START) {
            for (PhalanxSession session : List.copyOf(phalanxes.values())) {
                if (!validPhalanx(session)) endPhalanx(session.player.getUUID());
            }
            for (Charge charge : List.copyOf(charges.values())) {
                try {
                    if (!validCharge(charge)) {
                        cancelCharge(charge.player.getUUID());
                        continue;
                    }
                    if (!charge.controlReleased && !freeHorsePhase(charge)) {
                        accountNaturalMovement(charge);
                        stopHorizontalMotion(charge.mount);
                    }
                } catch (RuntimeException exception) {
                    cancelCharge(charge.player.getUUID());
                    throw exception;
                }
            }
            return;
        }
        clock++;
        for (PhalanxSession session : List.copyOf(phalanxes.values())) {
            try {
                tickPhalanx(session);
            } catch (RuntimeException exception) {
                endPhalanx(session.player.getUUID());
                throw exception;
            }
        }
        readyAt.values().removeIf(time -> time <= clock);
        cauldronInteractionAt.values().removeIf(time -> time < clock - 1);
        motion.cleanup(event.getServer().overworld().getGameTime());
        for (Charge charge : List.copyOf(charges.values())) {
            try {
                if (!tickCharge(charge)) cancelCharge(charge.player.getUUID());
            } catch (RuntimeException exception) {
                cancelCharge(charge.player.getUUID());
                throw exception;
            }
        }
        disabledShields.values().removeIf(disabled -> {
            if (!disabled.target.isAlive() || disabled.until <= clock) {
                return true;
            }
            if (isShield(disabled.target.getUseItem())) {
                disabled.target.stopUsingItem();
            }
            return false;
        });
    }

    private void tickPhalanx(PhalanxSession session) {
        if (!validPhalanx(session)) {
            endPhalanx(session.player.getUUID());
            return;
        }
        if (session.recovering) {
            if (session.level.getGameTime() >= session.recoveryStartGameTick + PhalanxNetwork.RECOVERY_TICKS)
                endPhalanx(session.player.getUUID(), PhalanxNetwork.Phase.END);
            else if (clock % 5 == 0) syncPhalanx(session, PhalanxNetwork.Phase.RECOVER);
            return;
        }
        long elapsed = session.level.getGameTime() - session.startedGameTick;
        if (elapsed == PhalanxNetwork.RAISE_TICKS
                || elapsed == PhalanxNetwork.RAISE_TICKS + PhalanxNetwork.GRIP_TICKS
                || elapsed % PhalanxNetwork.HEARTBEAT_INTERVAL_TICKS == 0) {
            syncPhalanx(session, phase(session));
        }
        session.retryAt.values().removeIf(time -> time <= clock);
        if (elapsed >= PhalanxNetwork.TOTAL_STARTUP_TICKS) phalanx(session);
    }

    private boolean tickCharge(Charge charge) {
        ServerPlayer player = charge.player;
        Entity mount = charge.mount;
        if (!validCharge(charge)) {
            return false;
        }
        if (!charge.controlReleased) charge.gate.applyPendingVertical(player);
        if (!validCharge(charge)) return false;
        if (!charge.controlReleased && !freeHorsePhase(charge)) {
            accountNaturalMovement(charge);
            stopHorizontalMotion(mount);
        }
        if (charge.finishing) {
            // Visual phases follow actual movement end, never the Ping/Pong fence.
            long elapsed = charge.level.getGameTime() - charge.movementEnded;
            MountedChargeNetwork.Phase phase = elapsed < CHARGE_THRUST_DELAY_TICKS
                    ? MountedChargeNetwork.Phase.THRUST_DELAY
                    : elapsed < CHARGE_THRUST_DELAY_TICKS + CHARGE_THRUST_TICKS
                    ? MountedChargeNetwork.Phase.THRUST
                    : elapsed < CHARGE_THRUST_DELAY_TICKS + CHARGE_THRUST_TICKS + CHARGE_RECOVERY_TICKS
                    ? MountedChargeNetwork.Phase.RECOVER
                    : elapsed < CHARGE_THRUST_DELAY_TICKS + CHARGE_THRUST_TICKS + CHARGE_END_TAIL_TICKS
                    ? MountedChargeNetwork.Phase.RESTORE : MountedChargeNetwork.Phase.END;
            if (phase != charge.phase) setChargePhase(charge, phase);
            if (!charge.controlReleased) {
                if (charge.gate.acknowledged()) releaseChargeControl(charge);
                else if (++charge.fenceTicks >= CONTROL_ACK_TIMEOUT_TICKS) {
                    LOGGER.warn("Spear charge synchronization timeout | player={} | mount={} | restoringControl=true",
                            player.getUUID(), mount.getUUID());
                    releaseChargeControl(charge);
                }
            }
            if (charge.phase != MountedChargeNetwork.Phase.END) refreshChargeViewers(charge);
            return charge.phase != MountedChargeNetwork.Phase.END || !charge.controlReleased;
        }
        if (charge.phase == MountedChargeNetwork.Phase.CHARGE_UP) {
            if (!charge.controlReleased) charge.gate.synchronize(mount);
            if (charge.level.getGameTime() - charge.started >= CHARGE_UP_TICKS) {
                if (charge.controlReleased) acquireChargeControl(charge);
                charge.lastPosition = mount.position();
                charge.dashOrigin = mount.position();
                if (mount instanceof Horse || mount instanceof net.minecraft.world.entity.animal.Pig) {
                    charge.direction = horizontalFacing(mount);
                }
                setChargePhase(charge, MountedChargeNetwork.Phase.DASH);
                chargeFeedback(charge.level, mount);
            } else refreshChargeViewers(charge);
            // The next two tick intervals are the two constant-speed movement steps.
            return true;
        }
        // Client X/Z never overwrite forced moves; Y still uses vanilla validation.
        if (charge.travelled > CHARGE_DISTANCE + EPSILON) {
            LOGGER.warn("Spear charge budget exceeded | player={} | mount={} | travelled={} | naturalTravelled={} | budget={}",
                    player.getUUID(), mount.getUUID(), charge.travelled, charge.naturalTravelled, CHARGE_DISTANCE);
            return finishMovement(charge);
        }
        if (charge.ticks++ >= CHARGE_DASH_TICKS) return finishMovement(charge);
        double distance = Math.min(CHARGE_DISTANCE - charge.travelled,
                CHARGE_DISTANCE / CHARGE_DASH_TICKS);
        if (distance <= EPSILON) {
            return finishMovement(charge);
        }
        int steps = (int) Math.ceil(distance / COLLISION_SUBSTEP);
        Vec3 step = charge.direction.scale(distance / steps);
        Vec3 passengerBasePosition = mount.position();
        List<ChargeSegment> damageSegments = new ArrayList<>();
        for (int i = 0; i < steps; i++) {
            AABB before = mount.getBoundingBox();
            if (!validCharge(charge)) return false;
            if (!clearSweptPath(charge, step, passengerBasePosition)) {
                flushChargeDamage(charge, damageSegments, mount.position().subtract(passengerBasePosition));
                return finishMovement(charge);
            }
            Vec3 old = mount.position();
            float oldStepHeight = mount.maxUpStep();
            try {
                mount.setMaxUpStep(0.0F);
                mount.move(MoverType.SELF, step);
            } finally {
                mount.setMaxUpStep(oldStepHeight);
            }
            Vec3 actual = mount.position().subtract(old);
            charge.travelled += SpearCombatMath.computeHorizontalSpeed(actual);
            charge.lastPosition = mount.position();
            hitChargePath(charge, before.minmax(mount.getBoundingBox()));
            damageSegments.add(new ChargeSegment(old, mount.position(), before.minmax(mount.getBoundingBox())));
            if (actual.subtract(step).lengthSqr() > EPSILON) {
                flushChargeDamage(charge, damageSegments, mount.position().subtract(passengerBasePosition));
                return finishMovement(charge);
            }
        }
        flushChargeDamage(charge, damageSegments, mount.position().subtract(passengerBasePosition));
        charge.lastPosition = mount.position();
        stopHorizontalMotion(mount);
        if (charge.travelled >= CHARGE_DISTANCE - EPSILON || charge.ticks >= CHARGE_DASH_TICKS) {
            return finishMovement(charge);
        }
        charge.gate.synchronize(mount);
        return true;
    }

    private boolean validCharge(Charge charge) {
        ServerPlayer player = charge.player;
        Entity mount = charge.mount;
        return !charge.closed && validPlayer(player, charge.stack) && player.getVehicle() == mount
                && player.getInventory().selected == charge.slot
                && SpearUseRestrictionEvents.allowedChargeMount(mount)
                && mount.getControllingPassenger() == player && !mount.isPassenger() && !mount.noPhysics
                && mount.isAlive() && !mount.isRemoved() && mount.level() == charge.level
                && player.level() == charge.level && charge.gate.ready();
    }

    private void accountNaturalMovement(Charge charge) {
        if (charge.phase != MountedChargeNetwork.Phase.DASH) {
            charge.lastPosition = charge.mount.position();
            return;
        }
        Vec3 current = charge.mount.position();
        Vec3 delta = current.subtract(charge.lastPosition);
        double natural = SpearCombatMath.computeHorizontalSpeed(delta);
        double remaining = Math.max(0.0D, CHARGE_DISTANCE - charge.travelled);
        charge.lastPosition = current;
        if (!Double.isFinite(delta.lengthSqr()) || !Double.isFinite(natural)) {
            finishMovement(charge);
            return;
        }
        charge.travelled += natural;
        charge.naturalTravelled += natural;
        // Settling may observe external movement, but must never create another attack.
        if (charge.finishing) return;
        if (natural > remaining + EPSILON
                || delta.lengthSqr() > MAX_NATURAL_SAMPLE_DISTANCE * MAX_NATURAL_SAMPLE_DISTANCE) {
            LOGGER.debug("Spear charge natural sweep skipped | player={} | reason=budget_or_discontinuity | distance={} | remaining={}",
                    charge.player.getUUID(), natural, remaining);
            finishMovement(charge);
            return;
        }
        if (natural <= EPSILON) return;
        int steps = Math.max(1, (int) Math.ceil(delta.length() / COLLISION_SUBSTEP));
        Vec3 step = delta.scale(1.0D / steps);
        // Reconstruct short swept boxes; never relocate the vehicle to inspect its past path.
        // Validate the ENTIRE observed segment before any RNG/effect, not a large endpoint AABB.
        for (Entity entity : charge.mount.getSelfAndPassengers().toList()) {
            AABB start = entity.getBoundingBox().move(delta.scale(-1.0D));
            for (int i = 0; i < steps; i++) {
                if (!clearBlockSweep(charge, entity, start.move(step.scale(i)), step)) {
                    LOGGER.debug("Spear charge natural sweep skipped | player={} | reason=blocked_path",
                            charge.player.getUUID());
                    finishMovement(charge);
                    return;
                }
            }
        }
        AABB start = charge.mount.getBoundingBox().move(delta.scale(-1.0D));
        for (int i = 0; i < steps; i++) {
            if (!validCharge(charge) || charge.finishing) return;
            hitChargePath(charge, start.move(step.scale(i)).expandTowards(step));
            Vec3 from = current.subtract(delta).add(step.scale(i));
            damageChargePath(charge, from, from.add(step), start.move(step.scale(i)).expandTowards(step), delta);
        }
    }

    private boolean finishMovement(Charge charge) {
        if (!charge.finishing) {
            charge.finishing = true;
            charge.movementEnded = charge.level.getGameTime();
            setChargePhase(charge, MountedChargeNetwork.Phase.THRUST_DELAY);
            stopHorizontalMotion(charge.mount);
            // Restore horse physics immediately; the fence only rejects stale vehicle packets.
            // Pong opens passthrough before later queued movement, not at the next server tick.
            try {
                if (charge.mount instanceof Horse && charge.speedLease != null) {
                    charge.speedLease.close();
                    charge.speedLease = null;
                }
            } finally {
                charge.gate.finishMovement(charge.mount, charge.mount instanceof Horse);
            }
        }
        return true;
    }

    private void setChargePhase(Charge charge, MountedChargeNetwork.Phase phase) {
        charge.phase = phase;
        charge.phaseStarted = switch (phase) {
            case CHARGE_UP -> charge.started;
            case DASH -> charge.started + CHARGE_UP_TICKS;
            case THRUST_DELAY -> charge.movementEnded;
            case THRUST -> charge.movementEnded + CHARGE_THRUST_DELAY_TICKS;
            case RECOVER -> charge.movementEnded + CHARGE_THRUST_DELAY_TICKS + CHARGE_THRUST_TICKS;
            case RESTORE -> charge.movementEnded + CHARGE_THRUST_DELAY_TICKS + CHARGE_THRUST_TICKS
                    + CHARGE_RECOVERY_TICKS;
            case END -> charge.movementEnded + CHARGE_THRUST_DELAY_TICKS + CHARGE_THRUST_TICKS
                    + CHARGE_END_TAIL_TICKS;
            case CANCEL -> charge.level.getGameTime();
        };
        if (phase == MountedChargeNetwork.Phase.END && !charge.cooldownStarted) {
            charge.cooldownStarted = true;
            readyAt.put(charge.player.getUUID(), clock + charge.cooldown);
            // ACK cleanup may continue, but cannot prolong the gameplay action window.
            ACTIVE_SKILLS.remove(charge.player.getUUID());
        }
        syncCharge(charge);
    }

    private void refreshChargeViewers(Charge charge) {
        if (charge.level.getGameTime() - charge.lastSync >= 5) syncCharge(charge);
    }

    private void syncCharge(Charge charge) {
        long now = charge.level.getGameTime();
        charge.lastSync = now;
        boolean terminal = charge.phase == MountedChargeNetwork.Phase.END
                || charge.phase == MountedChargeNetwork.Phase.CANCEL;
        MountedChargeNetwork.Status status = new MountedChargeNetwork.Status(charge.sequence,
                charge.phase, charge.started, charge.phaseStarted, now, charge.player.getId(),
                charge.player.getUUID(), charge.mount.getId(), charge.mount.getUUID(),
                charge.level.dimension().location(), charge.finishing ? charge.movementEnded
                + CHARGE_THRUST_DELAY_TICKS + CHARGE_THRUST_TICKS + CHARGE_END_TAIL_TICKS : -1);
        charge.viewers.add(charge.player.getUUID());
        for (ServerPlayer viewer : charge.level.players()) {
            if (viewer.distanceToSqr(charge.player) <= 32 * 32) charge.viewers.add(viewer.getUUID());
        }
        for (UUID id : charge.viewers) {
            ServerPlayer viewer = charge.player.server.getPlayerList().getPlayer(id);
            if (viewer == null || !terminal && viewer != charge.player
                    && (viewer.level() != charge.level || viewer.distanceToSqr(charge.player) > 32 * 32)) continue;
            try {
                MountedChargeNetwork.sendStatus(viewer, status);
            } catch (RuntimeException exception) {
                LOGGER.warn("Mounted skill status delivery failed | viewer={} | phase={}", id, charge.phase, exception);
            }
        }
        if (terminal) charge.viewers.clear();
    }

    private static boolean freeHorsePhase(Charge charge) {
        return charge.mount instanceof Horse && charge.phase != MountedChargeNetwork.Phase.DASH;
    }

    private static void acquireChargeControl(Charge charge) {
        charge.controlReleased = false;
        charge.gate.begin(charge.mount);
        charge.speedLease = new SpearChargeControl.SpeedLease(charge.player, charge.mount);
        stopHorizontalMotion(charge.mount);
        charge.gate.synchronize(charge.mount);
    }

    private static void releaseChargeControl(Charge charge) {
        if (charge.controlReleased) return;
        try {
            if (charge.speedLease != null) charge.speedLease.close();
        } finally {
            charge.gate.release();
            charge.controlReleased = true;
        }
    }

    private static boolean clearSweptPath(Charge charge, Vec3 step, Vec3 passengerBasePosition) {
        // Include riders and overhead obstacles; block shapes only so living targets can be hit.
        for (Entity entity : charge.mount.getSelfAndPassengers().toList()) {
            Vec3 riderOffset = charge.mount.position().subtract(passengerBasePosition);
            AABB box = entity.getBoundingBox();
            if (entity != charge.mount) {
                box = box.move(riderOffset);
            }
            if (!clearBlockSweep(charge, entity, box, step)) return false;
        }
        return true;
    }

    private static boolean clearBlockSweep(Charge charge, Entity entity, AABB box, Vec3 step) {
        AABB swept = box.expandTowards(step).deflate(EPSILON);
        BlockPos min = BlockPos.containing(swept.minX, swept.minY, swept.minZ);
        BlockPos max = BlockPos.containing(swept.maxX, swept.maxY, swept.maxZ);
        return charge.level.hasChunksAt(min, max) && charge.level.getWorldBorder().isWithinBounds(swept)
                && !charge.level.getBlockCollisions(entity, swept).iterator().hasNext();
    }

    private void hitChargePath(Charge charge, AABB swept) {
        DamageSource eligibilitySource = ActiveSkillDamageTypes.phalanx(charge.player);
        for (LivingEntity target : charge.level.getEntitiesOfClass(LivingEntity.class, swept)) {
            if (!eligible(charge.player, target, eligibilitySource) || !charge.hit.add(target.getUUID())) {
                continue;
            }
            // One independent roll per target for the entire dash, not per hand or per tick. Only raised shields can break.
            if (target.isBlocking() && charge.level.random.nextDouble() < SHIELD_BREAK_CHANCE) {
                breakHeldShield(target);
            }
        }
    }

    private void flushChargeDamage(Charge charge, List<ChargeSegment> segments, Vec3 actualTickMotion) {
        for (ChargeSegment segment : segments)
            damageChargePath(charge, segment.from, segment.to, segment.swept, actualTickMotion);
    }

    private record ChargeSegment(Vec3 from, Vec3 to, AABB swept) { }

    private void damageChargePath(Charge charge, Vec3 from, Vec3 to, AABB swept, Vec3 actualTickMotion) {
        Vec3 delta = SpearCombatMath.normalizeHorizontal(to.subtract(from));
        double length = SpearCombatMath.computeHorizontalSpeed(to.subtract(from));
        if (charge.finishing || charge.dashOrigin == null || length <= EPSILON) return;
        AABB search = new AABB(from.x, swept.minY, from.z, to.x, swept.maxY, to.z)
                .expandTowards(delta.scale(CHARGE_FORWARD_REACH))
                .inflate(CHARGE_PATH_HALF_WIDTH, 0.25D, CHARGE_PATH_HALF_WIDTH);
        Vec3 right = new Vec3(-delta.z, 0.0D, delta.x);
        DamageSource source = ActiveSkillDamageTypes.mountedCharge(charge.player, from);
        for (LivingEntity target : charge.level.getEntitiesOfClass(LivingEntity.class, search)) {
            if (!validCharge(charge)) return;
            Vec3 offset = target.position().subtract(from);
            double along = offset.dot(delta);
            double halfBb = target.getBbWidth() * 0.5D;
            if (along < -halfBb - EPSILON || along > length + CHARGE_FORWARD_REACH + halfBb + EPSILON
                    || Math.abs(offset.dot(right)) > CHARGE_PATH_HALF_WIDTH + halfBb
                    || charge.damaged.contains(target.getUUID()) || !eligible(charge.player, target, source)) continue;
            double y = (Math.max(swept.minY, target.getBoundingBox().minY)
                    + Math.min(swept.maxY, target.getBoundingBox().maxY)) * 0.5D;
            Vec3 closest = from.add(delta.scale(Math.max(0.0D, Math.min(length, along))));
            if (charge.level.clip(new ClipContext(new Vec3(closest.x, y, closest.z),
                    new Vec3(target.getX(), y, target.getZ()), ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE, charge.player)).getType() != HitResult.Type.MISS) continue;
            // Reserve BEFORE hurt: canceled/blocked damage must not repeat shield wear or mod hooks.
            charge.damaged.add(target.getUUID());
            // Rider position can lag forced vehicle movement; use actual completed tick displacement.
            Vec3 ownerMotion = actualTickMotion;
            Vec3 targetMotion = target instanceof Player targetPlayer
                    ? motion.getBestRecentMotion(targetPlayer, charge.level.getGameTime())
                    : SpearCombatMath.computeMotion3D(target);
            double relative = SpearCombatMath.computeRelativeSpeed3D(charge.direction, ownerMotion, targetMotion);
            double kinetic = SpearCombatMath.computeKineticMultiplier(relative);
            double base = charge.player.getAttributeValue(Attributes.ATTACK_DAMAGE)
                    + EnchantmentHelper.getDamageBonus(charge.stack, target.getMobType());
            double d = target.position().subtract(charge.dashOrigin).dot(charge.direction);
            float amount = (float) (base * kinetic * chargeDamageRatio(d));
            if (Float.isFinite(amount) && amount > 0.0F) {
                float before = target.getHealth() + target.getAbsorptionAmount();
                boolean accepted = target.hurt(source, amount);
                if (accepted) SpearPoisonEvents.afterSkillDamage(charge.player, target, charge.stack, before);
                if (accepted && target.getHealth() + target.getAbsorptionAmount() < before) {
                    SpearCombatEvents.recordKineticFeedback(charge.player, (float) (base * chargeDamageRatio(d)), amount,
                            kinetic, relative);
                    // S06 fix: dedicated impact sound on confirmed Mounted Charge hit (rate-limited per 2 ticks to prevent crowd clipping).
                    long gTick = charge.level.getGameTime();
                    if (gTick - charge.lastHitSoundTick >= 2L) {
                        charge.lastHitSoundTick = gTick;
                        ModSounds.play(charge.level, target.blockPosition(), ModSounds.SPEAR_THRUST_HIT,
                                SoundSource.PLAYERS, 0.90F, 0.92F + charge.player.getRandom().nextFloat() * 0.08F);
                    }
                }
                LOGGER.debug("Mounted charge hurt | player={} | target={} | d={} | kinetic={} | damage={} | accepted={}",
                        charge.player.getUUID(), target.getUUID(), d, kinetic, amount, accepted);
            }
        }
    }

    private void breakHeldShield(LivingEntity target) {
        InteractionHand hand = target.isUsingItem() && isShield(target.getUseItem())
                ? target.getUsedItemHand() : isShield(target.getMainHandItem())
                ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
        ItemStack shield = target.getItemInHand(hand);
        if (!isShield(shield)) {
            return;
        }
        Item shieldItem = shield.getItem();
        if (isShield(target.getUseItem())) {
            target.stopUsingItem();
        }
        if (target instanceof Player player) {
            player.getCooldowns().addCooldown(shieldItem, PROVISIONAL_SHIELD_DISABLE_TICKS);
        }
        disabledShields.put(target.getUUID(), new DisabledShield(target, clock + PROVISIONAL_SHIELD_DISABLE_TICKS));
        // Direct wear intentionally ignores Unbreaking RNG; never touches non-shield equipment.
        if (shield.isDamageableItem()) {
            long next = (long) shield.getDamageValue() + shieldDurabilityLoss(shield.getMaxDamage());
            if (next >= shield.getMaxDamage()) {
                target.broadcastBreakEvent(hand);
                shield.shrink(1);
                shield.setDamageValue(0);
            } else {
                shield.setDamageValue((int) next);
            }
        }
        target.level().broadcastEntityEvent(target, (byte) 30);
    }

    private static boolean isShield(ItemStack stack) {
        return !stack.isEmpty() && stack.canPerformAction(ToolActions.SHIELD_BLOCK);
    }

    private static void stopHorizontalMotion(Entity mount) {
        Vec3 velocity = mount.getDeltaMovement();
        mount.setDeltaMovement(0.0D, velocity.y, 0.0D);
        // Do not send a stale server Y velocity to a client-controlled mount.
        // Position authority and the synced speed attribute handle horizontal control.
    }

    @SubscribeEvent
    public void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        endPhalanx(event.getEntity().getUUID());
        lastSequences.remove(event.getEntity().getUUID());
        cancelCharge(event.getEntity().getUUID());
        SpearChargeControl.VehicleGate gate = vehicleGates.remove(event.getEntity().getUUID());
        if (gate != null) gate.close();
        cauldronInteractionAt.remove(event.getEntity().getUUID());
        // Deliberately retain shared cooldown until expiry: reconnect cannot reset it.
    }

    @SubscribeEvent
    public void onDimensionChange(PlayerEvent.PlayerChangedDimensionEvent event) {
        endPhalanx(event.getEntity().getUUID());
        cancelCharge(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        endPhalanx(event.getEntity().getUUID());
        cancelCharge(event.getEntity().getUUID());
    }

    private void cancelCharge(UUID playerId) {
        Charge charge = charges.remove(playerId);
        if (!phalanxes.containsKey(playerId)) ACTIVE_SKILLS.remove(playerId);
        if (charge != null) {
            if (!charge.cooldownStarted) {
                charge.cooldownStarted = true;
                readyAt.put(playerId, clock + charge.cooldown);
            }
            charge.closed = true;
            LOGGER.debug("Spear charge ended | player={} | ticks={} | travelled={} | settling={} | usingItem={} | sameStack={}",
                    playerId, charge.ticks, charge.travelled, charge.finishing,
                    charge.player.isUsingItem(), charge.player.getMainHandItem() == charge.stack);
            try {
                if (charge.phase != MountedChargeNetwork.Phase.END) {
                    setChargePhase(charge, MountedChargeNetwork.Phase.CANCEL);
                }
            } finally {
                try {
                    if (!charge.controlReleased && !freeHorsePhase(charge)) {
                        stopHorizontalMotion(charge.mount);
                        charge.gate.synchronize(charge.mount);
                    }
                } finally {
                    releaseChargeControl(charge);
                    charge.viewers.clear();
                }
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onDismount(EntityMountEvent event) {
        if (event.getEntityMounting() instanceof ServerPlayer player) endPhalanx(player.getUUID());
        if (event.isDismounting() && event.getEntityMounting() instanceof ServerPlayer player) {
            cancelCharge(player.getUUID());
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onDeath(LivingDeathEvent event) {
        cancelEntityCharges(event.getEntity());
    }

    @SubscribeEvent
    public void onEntityLeave(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide()) cancelEntityCharges(event.getEntity());
    }

    private void cancelEntityCharges(Entity entity) {
        if (entity instanceof ServerPlayer) endPhalanx(entity.getUUID());
        for (Charge charge : List.copyOf(charges.values())) {
            if (charge.mount == entity || charge.player == entity) cancelCharge(charge.player.getUUID());
        }
    }

    @SubscribeEvent
    public void onServerStopping(ServerStoppingEvent event) {
        for (UUID id : List.copyOf(phalanxes.keySet())) endPhalanx(id);
        for (UUID playerId : List.copyOf(charges.keySet())) cancelCharge(playerId);
        for (SpearChargeControl.VehicleGate gate : vehicleGates.values()) gate.close();
        vehicleGates.clear();
    }

    @SubscribeEvent
    public void onServerStopped(ServerStoppedEvent event) {
        for (UUID id : List.copyOf(phalanxes.keySet())) endPhalanx(id);
        lastSequences.clear();
        for (UUID playerId : List.copyOf(charges.keySet())) cancelCharge(playerId);
        for (SpearChargeControl.VehicleGate gate : vehicleGates.values()) gate.close();
        vehicleGates.clear();
        ACTIVE_SKILLS.clear();
        readyAt.clear();
        cauldronInteractionAt.clear();
        disabledShields.clear();
        clock = 0L;
    }

    private record DisabledShield(LivingEntity target, long until) { }

    private static final class PhalanxSession {
        private final ServerPlayer player;
        private final ItemStack stack;
        private final ItemStack stackSnapshot;
        private final ServerLevel level;
        private final int slot;
        private final int entityId;
        private final long sequence;
        private final long startedGameTick;
        private long revision;
        private boolean recovering;
        private long recoveryStartGameTick;
        private int balance;
        private long lastHeartbeat;
        private final Set<UUID> hit = new HashSet<>();
        private final Set<UUID> viewers = new HashSet<>();
        private final Map<UUID, Long> retryAt = new HashMap<>();

        private PhalanxSession(ServerPlayer player, ItemStack stack, long sequence, long clock) {
            this.player = player;
            this.stack = stack;
            this.stackSnapshot = stack.copy();
            this.level = player.serverLevel();
            this.slot = player.getInventory().selected;
            this.entityId = player.getId();
            this.sequence = sequence;
            this.startedGameTick = level.getGameTime();
            this.lastHeartbeat = clock;
        }
    }

    private static final class Charge {
        private final ServerPlayer player;
        private final ItemStack stack;
        private final Entity mount;
        private final ServerLevel level;
        private Vec3 direction;
        private final Set<UUID> hit = new HashSet<>();
        private final Set<UUID> damaged = new HashSet<>();
        private Vec3 dashOrigin;
        private final Set<UUID> viewers = new HashSet<>();
        private final long sequence;
        private final long started;
        private final int slot;
        private long phaseStarted;
        private long movementEnded;
        private long lastSync;
        private MountedChargeNetwork.Phase phase = MountedChargeNetwork.Phase.CHARGE_UP;
        private boolean controlReleased = true;
        private final SpearChargeControl.VehicleGate gate;
        private SpearChargeControl.SpeedLease speedLease;
        private Vec3 lastPosition;
        private int ticks;
        private double travelled;
        private double naturalTravelled;
        private boolean finishing;
        private boolean closed;
        private int fenceTicks;
        private int cooldown;
        private boolean cooldownStarted;
        private long lastHitSoundTick = Long.MIN_VALUE;

        private Charge(ServerPlayer player, ItemStack stack, Entity mount, Vec3 direction,
                       SpearChargeControl.VehicleGate gate, long sequence) {
            this.player = player;
            this.stack = stack;
            this.mount = mount;
            this.level = player.serverLevel();
            this.direction = direction;
            this.lastPosition = mount.position();
            this.gate = gate;
            this.sequence = sequence;
            this.started = level.getGameTime();
            this.phaseStarted = started;
            this.slot = player.getInventory().selected;
            // P1-09: subtle couched-lance windup cue when CHARGE_UP begins.
            ModSounds.play(level, player.blockPosition(), ModSounds.SPEAR_PHALANX_BRACE,
                    SoundSource.PLAYERS, 0.48F, 0.88F);
        }
    }
}
