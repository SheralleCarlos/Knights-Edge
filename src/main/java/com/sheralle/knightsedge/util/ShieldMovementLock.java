package com.sheralle.knightsedge.util;

import com.mojang.logging.LogUtils;
import com.sheralle.knightsedge.KnightsEdge;
import com.sheralle.knightsedge.event.ShieldSpearEvents;
import com.sheralle.knightsedge.event.StanceEvents;
import net.minecraft.network.protocol.game.ClientboundUpdateAttributesPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.ForgeMod;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.UUID;

/** Suppress voluntary acceleration, never positions, gravity or general entity velocity. */
@Mod.EventBusSubscriber(modid = KnightsEdge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ShieldMovementLock {
    public static final UUID MODIFIER_ID = UUID.fromString("d0600002-5b1e-4d70-9a55-534849454c44");
    private static final ThreadLocal<JumpSnapshot> JUMP = new ThreadLocal<>();

    private ShieldMovementLock() { }

    public static void update(ServerPlayer player, boolean active) {
        ArrayList<AttributeInstance> changed = new ArrayList<>();
        set(player.getAttribute(Attributes.MOVEMENT_SPEED), active, changed);
        set(player.getAttribute(ForgeMod.SWIM_SPEED.get()), active, changed);
        if (active) clearInput(player);
        if (!changed.isEmpty()) {
            ClientboundUpdateAttributesPacket packet = new ClientboundUpdateAttributesPacket(player.getId(), changed);
            try { player.serverLevel().getChunkSource().broadcastAndSend(player, packet); }
            catch (RuntimeException error) { LogUtils.getLogger().warn("Shield movement attribute broadcast failed", error); }
            try {
                if (player.connection != null && player.connection.connection.isConnected()) player.connection.send(packet);
            } catch (RuntimeException error) {
                LogUtils.getLogger().warn("Shield movement attribute owner sync failed", error);
            }
        }
    }

    private static void set(AttributeInstance attribute, boolean active, ArrayList<AttributeInstance> changed) {
        if (attribute == null) return;
        boolean present = attribute.getModifier(MODIFIER_ID) != null;
        if (active && !present) {
            attribute.addTransientModifier(new AttributeModifier(MODIFIER_ID, "Shield spear voluntary movement lock",
                    -1.0D, AttributeModifier.Operation.MULTIPLY_TOTAL));
            changed.add(attribute);
        } else if (!active && present) {
            attribute.removeModifier(MODIFIER_ID);
            changed.add(attribute);
        }
    }

    public static void clearInput(ServerPlayer player) {
        player.xxa = 0;
        player.yya = 0;
        player.zza = 0;
        player.setJumping(false);
        player.setSprinting(false);
    }

    /** Vanilla derives a jump callback from a movement packet; preserve its prior external Y velocity. */
    public static void handleMovement(ServerPlayer player, Runnable vanilla) {
        if (!locked(player)) { vanilla.run(); return; }
        clearInput(player);
        JumpSnapshot previous = JUMP.get();
        JUMP.set(new JumpSnapshot(player, player.getDeltaMovement()));
        try { vanilla.run(); }
        finally {
            if (previous == null) JUMP.remove();
            else JUMP.set(previous);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void jump(LivingEvent.LivingJumpEvent event) {
        JumpSnapshot snapshot = JUMP.get();
        if (snapshot != null && event.getEntity() == snapshot.player
                && locked(snapshot.player)) {
            Vec3 current = snapshot.player.getDeltaMovement();
            // clearInput disabled vanilla's sprint jump bonus before this callback.
            // Restore only the Y overwritten by jumpFromGround; retain horizontal/external motion.
            snapshot.player.setDeltaMovement(current.x, snapshot.velocity.y, current.z);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void tick(TickEvent.PlayerTickEvent event) {
        if (event.phase == TickEvent.Phase.END && event.player instanceof ServerPlayer player)
            update(player, ShieldSpearEvents.isMovementLocked(player));
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void livingTick(LivingEvent.LivingTickEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && locked(player)) {
            clearInput(player);
        }
    }

    private record JumpSnapshot(ServerPlayer player, Vec3 velocity) { }

    private static boolean locked(ServerPlayer player) {
        return ShieldSpearEvents.isMovementLocked(player) || StanceEvents.isMovementLocked(player);
    }
}
