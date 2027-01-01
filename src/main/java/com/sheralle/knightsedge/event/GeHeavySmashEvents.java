package com.sheralle.knightsedge.event;

import com.mojang.logging.LogUtils;
import com.sheralle.knightsedge.KnightsEdge;
import com.sheralle.knightsedge.network.GeHeavySmashNetwork;
import com.sheralle.knightsedge.registry.ModSounds;
import com.sheralle.knightsedge.util.GeAttackRuntime;
import com.sheralle.knightsedge.util.GeCombatMath;
import com.sheralle.knightsedge.util.GeCombatTargets;
import com.sheralle.knightsedge.util.GeHeavySmashContract;
import com.sheralle.knightsedge.util.SpearAttackStrength;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityMountEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerContainerEvent;
import net.minecraftforge.event.entity.player.PlayerDestroyItemEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Server authority for the fixed Ge ground heavy smash. */
@Mod.EventBusSubscriber(modid = KnightsEdge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class GeHeavySmashEvents {
    private static final Map<UUID, Ledger> LEDGERS = new HashMap<>();
    private static final Map<UUID, Session> SESSIONS = new HashMap<>();
    private static final Map<UUID, Long> COOLDOWNS = new HashMap<>();

    private GeHeavySmashEvents() { }

    public static boolean isExecuting(Player player) {
        return !player.level().isClientSide() && SESSIONS.containsKey(player.getUUID());
    }

    private static long now(ServerPlayer player) { return player.serverLevel().getGameTime(); }

    private static boolean baseValid(ServerPlayer player) {
        return GeAttackRuntime.isGeItem(player.getMainHandItem()) && player.isAlive() && !player.isRemoved()
                && !player.isSpectator() && !player.isSleeping() && !player.isPassenger() && !player.isFallFlying()
                && !player.noPhysics && !player.isUsingItem() && player.containerMenu == player.inventoryMenu
                && player.connection != null && player.connection.connection.isConnected()
                && !ShieldSpearEvents.groundShieldPriority(player) && !SpearUseRestrictionEvents.blocksSkill(player)
                && !StanceEvents.blocksOtherSkills(player) && !SpearActiveSkillEvents.isSkillExecuting(player)
                && !SpearThrustEvents.isExecuting(player);
    }

    private static boolean valid(Session session) {
        ServerPlayer player = session.player;
        return baseValid(player) && player.getMainHandItem() == session.stack
                && player.getInventory().selected == session.slot
                && player.level().dimension().location().equals(session.dimension)
                && now(player) >= session.start;
    }

    public static void handleInput(ServerPlayer player, GeHeavySmashNetwork.Input input) {
        if (input.sequence() <= 0) return;
        Ledger ledger = LEDGERS.computeIfAbsent(player.getUUID(), ignored -> new Ledger());
        Session current = SESSIONS.get(player.getUUID());
        if (current != null && (current.player != player || !valid(current))) {
            cancel(current, GeHeavySmashNetwork.RejectReason.INVALID_STATE);
            current = null;
        }
        if (input.slot() < 0 || input.slot() > 8 || input.slot() != player.getInventory().selected
                || !input.dimension().equals(player.level().dimension().location())) {
            if (current != null && current.sequence == input.sequence())
                cancel(current, GeHeavySmashNetwork.RejectReason.INVALID_CONTEXT);
            else reject(player, ledger, input, GeHeavySmashNetwork.RejectReason.INVALID_CONTEXT);
            return;
        }
        if (current != null && current.sequence == input.sequence()) {
            if (input.action() == GeHeavySmashNetwork.Action.CANCEL)
                cancel(current, GeHeavySmashNetwork.RejectReason.NONE);
            else sync(current);
            return;
        }
        if (input.sequence() <= ledger.sequence) {
            reject(player, ledger, input, GeHeavySmashNetwork.RejectReason.STALE_SEQUENCE);
            return;
        }
        ledger.sequence = input.sequence();
        if (input.action() != GeHeavySmashNetwork.Action.START) {
            reject(player, ledger, input, GeHeavySmashNetwork.RejectReason.STALE_SEQUENCE);
            return;
        }
        if (current != null || !baseValid(player)) {
            reject(player, ledger, input, current != null ? GeHeavySmashNetwork.RejectReason.BUSY
                    : GeHeavySmashNetwork.RejectReason.INVALID_STATE);
            return;
        }
        if (now(player) < COOLDOWNS.getOrDefault(player.getUUID(), Long.MIN_VALUE)) {
            reject(player, ledger, input, GeHeavySmashNetwork.RejectReason.COOLDOWN);
            return;
        }
        Session session = new Session(player, input, now(player));
        SESSIONS.put(player.getUUID(), session);
        COOLDOWNS.put(player.getUUID(), session.end);
        player.resetAttackStrengthTicker();
        ModSounds.play(player.level(), player.blockPosition(), ModSounds.GE_SMASH_WINDUP, SoundSource.PLAYERS, 0.85F, 0.98F);
        sync(session);
    }

    private static void impact(Session session) {
        if (session.impacted || !valid(session)) return;
        session.impacted = true;
        session.phase = GeHeavySmashNetwork.Phase.IMPACT;
        sync(session);
        ServerPlayer player = session.player;
        // Subtle heavy-impact ground dust & crit spark ring matching the downward Ge slam (pure visuals).
        var level = player.serverLevel();
        double yaw = Math.toRadians(player.getYRot());
        double ix = player.getX() - Math.sin(yaw) * 2.0D;
        double iz = player.getZ() + Math.cos(yaw) * 2.0D;
        double iy = player.getY() + 0.15D;
        var groundPos = net.minecraft.core.BlockPos.containing(ix, player.getY() - 0.5D, iz);
        var groundState = level.getBlockState(groundPos);
        if (!groundState.isAir()) {
            level.sendParticles(new net.minecraft.core.particles.BlockParticleOption(
                    net.minecraft.core.particles.ParticleTypes.BLOCK, groundState),
                    ix, iy, iz, 18, 0.55D, 0.12D, 0.55D, 0.16D);
        }
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.CAMPFIRE_COSY_SMOKE,
                ix, iy + 0.1D, iz, 6, 0.45D, 0.08D, 0.45D, 0.025D);
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.CRIT,
                ix, iy + 0.7D, iz, 10, 0.40D, 0.35D, 0.40D, 0.18D);
        try {
            for (GeCombatTargets.Target contact : GeCombatTargets.targets(player)) {
                if (!valid(session)) break;
                LivingEntity target = contact.entity();
                if (!session.hit.add(target.getUUID())) continue;
                SpearThrustEvents.attackGeTarget(player, session.stack, target, true,
                        GeCombatMath.HEAVY_MULTIPLIER * contact.falloff());
            }
            float slamVol = session.hit.isEmpty() ? 0.85F : 1.0F;
            float slamPitch = (session.hit.isEmpty() ? 0.90F : 1.00F) + (player.getRandom().nextFloat() - 0.5F) * 0.06F;
            ModSounds.play(level, net.minecraft.core.BlockPos.containing(ix, iy, iz), ModSounds.GE_SMASH_IMPACT, SoundSource.PLAYERS, slamVol, slamPitch);
        } finally {
            SpearAttackStrength.set(player, now(player) - session.start);
        }
        if (SESSIONS.get(player.getUUID()) == session) {
            session.phase = GeHeavySmashNetwork.Phase.RECOVER;
            sync(session);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void tick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)) return;
        Session session = SESSIONS.get(player.getUUID());
        if (session == null) return;
        try {
            if (session.player != player || !valid(session)) {
                cancel(session, GeHeavySmashNetwork.RejectReason.INVALID_STATE);
                return;
            }
            long tick = now(player);
            if (!session.impacted && tick >= session.impact) impact(session);
            if (SESSIONS.get(player.getUUID()) != session) return;
            if (tick >= session.end) finish(session);
            else if (tick % 5 == 0) sync(session);
        } catch (RuntimeException error) {
            cancel(session, GeHeavySmashNetwork.RejectReason.INVALID_STATE);
            throw error;
        }
    }

    private static void finish(Session session) {
        if (!SESSIONS.remove(session.player.getUUID(), session)) return;
        session.phase = GeHeavySmashNetwork.Phase.END;
        sync(session);
    }

    private static void cancel(Session session, GeHeavySmashNetwork.RejectReason reason) {
        if (!SESSIONS.remove(session.player.getUUID(), session)) return;
        session.reason = reason;
        session.phase = GeHeavySmashNetwork.Phase.CANCEL;
        sync(session);
    }

    private static void sync(Session session) {
        ServerPlayer player = session.player;
        long tick = now(player);
        GeHeavySmashNetwork.Status status = new GeHeavySmashNetwork.Status(session.sequence,
                ++session.revision, session.phase, session.reason, player.getId(), player.getUUID(),
                session.dimension, session.slot, session.start, session.impact, session.end, tick);
        boolean terminal = session.phase == GeHeavySmashNetwork.Phase.END
                || session.phase == GeHeavySmashNetwork.Phase.CANCEL;
        session.viewers.add(player.getUUID());
        for (ServerPlayer viewer : player.serverLevel().players())
            if (viewer.distanceToSqr(player) <= GeHeavySmashNetwork.VISUAL_RADIUS * GeHeavySmashNetwork.VISUAL_RADIUS)
                session.viewers.add(viewer.getUUID());
        for (UUID id : session.viewers) {
            ServerPlayer viewer = player.server.getPlayerList().getPlayer(id);
            if (viewer == null || !terminal && viewer != player && (viewer.level() != player.level()
                    || viewer.distanceToSqr(player) > GeHeavySmashNetwork.VISUAL_RADIUS * GeHeavySmashNetwork.VISUAL_RADIUS))
                continue;
            try { GeHeavySmashNetwork.sendStatus(viewer, status); }
            catch (RuntimeException error) { LogUtils.getLogger().warn("Ge heavy-smash sync failed for {}", id, error); }
        }
        if (terminal) session.viewers.clear();
    }

    private static void reject(ServerPlayer player, Ledger ledger, GeHeavySmashNetwork.Input input,
                               GeHeavySmashNetwork.RejectReason reason) {
        ledger.sequence = Math.max(ledger.sequence, input.sequence());
        long tick = now(player);
        GeHeavySmashNetwork.sendStatus(player, new GeHeavySmashNetwork.Status(input.sequence(),
                ++ledger.revision, GeHeavySmashNetwork.Phase.REJECT, reason, player.getId(), player.getUUID(),
                player.level().dimension().location(), player.getInventory().selected,
                -1, -1, COOLDOWNS.getOrDefault(player.getUUID(), -1L), tick));
    }

    private static void invalidate(ServerPlayer player) {
        Session session = SESSIONS.get(player.getUUID());
        if (session != null) cancel(session, GeHeavySmashNetwork.RejectReason.INVALID_STATE);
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
        if (session != null && (event.getOriginal() == session.stack || !valid(session))) invalidate(player);
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            invalidate(player); LEDGERS.remove(player.getUUID());
        }
    }
    @SubscribeEvent public static void stopping(ServerStoppingEvent event) {
        for (Session session : List.copyOf(SESSIONS.values()))
            cancel(session, GeHeavySmashNetwork.RejectReason.INVALID_STATE);
        SESSIONS.clear(); LEDGERS.clear(); COOLDOWNS.clear();
    }

    private static final class Ledger { long sequence; long revision; }

    private static final class Session {
        final ServerPlayer player;
        final ItemStack stack;
        final long sequence;
        final int slot;
        final ResourceLocation dimension;
        final long start;
        final long impact;
        final long end;
        final Set<UUID> hit = new HashSet<>();
        final Set<UUID> viewers = new HashSet<>();
        long revision;
        boolean impacted;
        GeHeavySmashNetwork.Phase phase = GeHeavySmashNetwork.Phase.WINDUP;
        GeHeavySmashNetwork.RejectReason reason = GeHeavySmashNetwork.RejectReason.NONE;

        Session(ServerPlayer player, GeHeavySmashNetwork.Input input, long tick) {
            this.player = player; stack = player.getMainHandItem(); sequence = input.sequence();
            slot = input.slot(); dimension = input.dimension(); start = tick;
            impact = start + GeHeavySmashContract.WINDUP_TICKS;
            end = start + GeHeavySmashContract.ACTION_TICKS;
        }
    }
}
