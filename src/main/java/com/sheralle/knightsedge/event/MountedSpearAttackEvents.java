package com.sheralle.knightsedge.event;

import com.mojang.logging.LogUtils;
import com.sheralle.knightsedge.KnightsEdge;
import com.sheralle.knightsedge.item.GeItem;
import com.sheralle.knightsedge.item.SpearItem;
import com.sheralle.knightsedge.registry.ModSounds;
import net.minecraft.sounds.SoundSource;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Validates vanilla attack packets only. The client is the sole repeat dispatcher. */
@Mod.EventBusSubscriber(modid = KnightsEdge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class MountedSpearAttackEvents {
    private static final org.slf4j.Logger LOGGER = LogUtils.getLogger();
    private static final Map<UUID, Long> NEXT_ATTACK = new HashMap<>();

    private MountedSpearAttackEvents() { }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void validate(AttackEntityEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !mobile(player)
                || !(player.getMainHandItem().getItem() instanceof SpearItem)) return;
        // Mounted Ge LMB uses the trajectory-synced left crescent sweep in RidingSurgeEvents (never tick-0 vanilla hit).
        if (player.isPassenger() && !player.isFallFlying() && player.getMainHandItem().getItem() instanceof GeItem) {
            event.setCanceled(true);
            return;
        }
        Entity target = event.getTarget();
        if (!player.isAlive() || player.isSpectator() || player.isSleeping() || player.isUsingItem()
                || player.containerMenu != player.inventoryMenu || player.noPhysics
                || SpearActiveSkillEvents.isSkillExecuting(player) || StanceEvents.blocksOtherSkills(player)
                || player.server.overworld().getGameTime() < NEXT_ATTACK.getOrDefault(player.getUUID(), Long.MIN_VALUE)
                || !eligible(player, target) || !player.canReach(target, 0.0D)) {
            event.setCanceled(true);
            LOGGER.debug("Mobile spear attack rejected | player={} | target={} | flying={} | mounted={} | tick={} | nextAttack={}",
                    player.getUUID(), target.getUUID(), player.isFallFlying(), player.isPassenger(),
                    player.server.overworld().getGameTime(), NEXT_ATTACK.getOrDefault(player.getUUID(), Long.MIN_VALUE));
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void accepted(AttackEntityEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !mobile(player)
                || !(player.getMainHandItem().getItem() instanceof SpearItem)) return;
        float delay = player.getCurrentItemAttackStrengthDelay();
        long ticks = Float.isFinite(delay) && delay > 0.0F ? Math.max(1L, (long) Math.ceil(delay)) : Integer.MAX_VALUE;
        NEXT_ATTACK.put(player.getUUID(), player.server.overworld().getGameTime() + ticks);
        boolean ge = player.getMainHandItem().getItem() instanceof GeItem;
        ModSounds.play(player.level(), player.blockPosition(),
                ge ? ModSounds.GE_HOOK_SWING
                        : player.isFallFlying() ? ModSounds.SPEAR_ELYTRA_STRIKE : ModSounds.SPEAR_MOUNT_THRUST,
                SoundSource.PLAYERS, 0.92F, 0.97F + player.getRandom().nextFloat() * 0.06F);
        // No attack(), hurt(), swing(), or cooldown reset here: vanilla continues exactly once.
    }

    private static boolean eligible(ServerPlayer player, Entity target) {
        if (!target.isAlive() || target.isSpectator() || target.getRootVehicle() == player.getRootVehicle()
                || target.isInvulnerableTo(player.damageSources().playerAttack(player))
                || player.isAlliedTo(target) || target.isAlliedTo(player) || !player.hasLineOfSight(target)) return false;
        if (target instanceof OwnableEntity owned && owned.getOwner() != null
                && (owned.getOwner() == player || player.isAlliedTo(owned.getOwner()))) return false;
        return !(target instanceof Player other) || player.server.isPvpAllowed()
                && player.canHarmPlayer(other) && !other.getAbilities().invulnerable;
    }

    private static boolean mobile(ServerPlayer player) {
        return player.isPassenger() || player.isFallFlying();
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        NEXT_ATTACK.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onStop(ServerStoppedEvent event) { NEXT_ATTACK.clear(); }
}
