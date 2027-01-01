package com.sheralle.knightsedge.util;

import com.sheralle.knightsedge.KnightsEdge;
import com.sheralle.knightsedge.event.StanceEvents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import net.minecraft.world.item.enchantment.ProtectionEnchantment;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.HashSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

/** Vanilla explosions bypass knockback resistance: remove only their recorded impulse, not damage. */
@Mod.EventBusSubscriber(modid = KnightsEdge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class StanceExplosionImmunity {
    private static final List<Pending> PENDING = new ArrayList<>(); // Server thread only.
    private static final Map<UUID, ConcurrentLinkedQueue<Delivery>> DELIVERIES = new ConcurrentHashMap<>();

    private StanceExplosionImmunity() { }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void detonate(ExplosionEvent.Detonate event) {
        if (event.getLevel().isClientSide()) return;
        Explosion explosion = event.getExplosion();
        var seen = new HashSet<UUID>();
        for (var entity : event.getAffectedEntities()) {
            if (!(entity instanceof ServerPlayer player) || !StanceEvents.isMovementLocked(player)
                    || !seen.add(player.getUUID())) continue;
            Delivery delivery = new Delivery(explosion.getPosition(), player.getId(),
                    System.nanoTime() + 30_000_000_000L, unrecordedCreativeImpulse(explosion, player));
            PENDING.add(new Pending(player, player.level(), explosion, delivery));
            DELIVERIES.computeIfAbsent(player.getUUID(), ignored -> new ConcurrentLinkedQueue<>())
                    .add(delivery);
        }
    }

    /** Explosion adds this impulse even when its later creative-flight map insertion is skipped. */
    private static Vec3 unrecordedCreativeImpulse(Explosion explosion, ServerPlayer player) {
        if (!player.isCreative() || !player.getAbilities().flying || player.ignoreExplosion()) return null;
        // Forge 47's Detonate drops the passed diameter and Explosion exposes no radius getter.
        // Read the actual 1.20.1 radius (SRG f_46017_), never infer it from damage or velocity.
        float radius = ObfuscationReflectionHelper.getPrivateValue(Explosion.class, explosion, "f_46017_");
        float diameter = radius * 2.0F;
        if (!Float.isFinite(diameter) || diameter <= 0) return Vec3.ZERO;
        Vec3 origin = explosion.getPosition();
        double distance = Math.sqrt(player.distanceToSqr(origin)) / diameter;
        if (!Double.isFinite(distance) || distance > 1) return Vec3.ZERO;
        double x = player.getX() - origin.x;
        double y = player.getEyeY() - origin.y;
        double z = player.getZ() - origin.z;
        double length = Math.sqrt(x * x + y * y + z * z);
        if (!Double.isFinite(length) || length == 0) return Vec3.ZERO;
        double impact = (1.0D - distance) * Explosion.getSeenPercent(origin, player);
        double damped = ProtectionEnchantment.getExplosionKnockbackAfterDampener(player, impact);
        // Same operations as Explosion.explode, including eye direction and blast-protection dampening.
        Vec3 impulse = new Vec3(x / length * damped, y / length * damped, z / length * damped);
        return Double.isFinite(impulse.lengthSqr()) ? impulse : Vec3.ZERO;
    }

    /** Called before voluntary movement/physics; preserves gravity and unrelated velocity components. */
    public static void drain(ServerPlayer player) {
        PENDING.removeIf(pending -> {
            if (pending.player != player) return false;
            if (!player.isRemoved() && player.level() == pending.level) {
                Vec3 impulse = pending.explosion.getHitPlayers().get(player);
                if (impulse == null) impulse = pending.delivery.unrecordedImpulse;
                if (impulse != null && Double.isFinite(impulse.lengthSqr()))
                    player.setDeltaMovement(player.getDeltaMovement().subtract(impulse));
            }
            // Ordering marker shares the connection's outbound event loop. Motion packets
            // generated before subtraction still include the blast; later packets do not.
            if (player.connection != null)
                player.connection.connection.channel().eventLoop().execute(() -> pending.delivery.drainedOnWire = true);
            return true;
        });
    }

    /** Netty consumes metadata and its event-loop-owned marker, never entities or session maps. */
    static Delivery consumeDelivery(UUID playerId, double x, double y, double z) {
        ConcurrentLinkedQueue<Delivery> queue = DELIVERIES.get(playerId);
        if (queue == null) return null;
        long now = System.nanoTime();
        queue.removeIf(delivery -> delivery.expiresAt < now);
        for (Delivery delivery : queue) {
            if (delivery.position.x == x && delivery.position.y == y && delivery.position.z == z
                    && queue.remove(delivery)) return delivery;
        }
        return null;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void beforePhysics(LivingEvent.LivingTickEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) drain(player);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void tick(TickEvent.ServerTickEvent event) {
        for (Pending pending : List.copyOf(PENDING)) drain(pending.player);
        long now = System.nanoTime();
        DELIVERIES.values().forEach(queue -> queue.removeIf(delivery -> delivery.expiresAt < now));
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        PENDING.removeIf(pending -> pending.player.getUUID().equals(event.getEntity().getUUID()));
        DELIVERIES.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void stopping(ServerStoppingEvent event) { PENDING.clear(); DELIVERIES.clear(); }

    private record Pending(ServerPlayer player, Level level, Explosion explosion, Delivery delivery) { }

    static final class Delivery {
        final Vec3 position;
        final int entityId;
        final long expiresAt;
        final Vec3 unrecordedImpulse; // Immutable server-captured creative-flight blast contribution, or null.
        boolean drainedOnWire; // Read/written only on the connection's Netty event loop.

        Delivery(Vec3 position, int entityId, long expiresAt, Vec3 unrecordedImpulse) {
            this.position = position; this.entityId = entityId; this.expiresAt = expiresAt;
            this.unrecordedImpulse = unrecordedImpulse;
        }
    }
}
