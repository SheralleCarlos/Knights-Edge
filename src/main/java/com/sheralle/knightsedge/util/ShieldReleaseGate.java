package com.sheralle.knightsedge.util;

import com.sheralle.knightsedge.event.ShieldSpearEvents;
import com.sheralle.knightsedge.event.StanceEvents;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelPromise;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketUtils;
import net.minecraft.network.protocol.game.ServerGamePacketListener;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.world.phys.Vec3;
import java.util.UUID;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;

/** Shield release and voluntary input are gated on the server thread; positions are never rewritten. */
public final class ShieldReleaseGate extends ChannelDuplexHandler implements AutoCloseable {
    private static final String NAME = "knights_edge_shield_release";
    private final MinecraftServer server;
    private final Connection connection;
    private final UUID playerId;
    private final List<ExplosionDelivery> explosions = new ArrayList<>(); // Netty event loop only.
    private volatile boolean closed;

    public ShieldReleaseGate(ServerPlayer player) {
        server = player.server;
        connection = player.connection.connection;
        playerId = player.getUUID();
        connection.channel().eventLoop().execute(() -> {
            if (closed || !connection.isConnected()) return;
            ChannelHandlerContext handler = connection.channel().pipeline().context(connection);
            if (handler != null && connection.channel().pipeline().get(NAME) == null) {
                connection.channel().pipeline().addBefore(handler.name(), NAME, this);
            }
        });
    }

    @Override
    public void write(ChannelHandlerContext context, Object message, ChannelPromise promise) throws Exception {
        explosions.removeIf(delivery -> delivery.token.drainedOnWire || delivery.token.expiresAt < System.nanoTime());
        if (!closed && message instanceof ClientboundExplodePacket packet) {
            var token = StanceExplosionImmunity.consumeDelivery(playerId, packet.getX(), packet.getY(), packet.getZ());
            if (token != null) {
                Vec3 impulse = new Vec3(packet.getKnockbackX(), packet.getKnockbackY(), packet.getKnockbackZ());
                // The creative-flight packet has no map entry, not proof that the server applied no impulse.
                if (impulse.lengthSqr() == 0 && token.unrecordedImpulse != null) impulse = token.unrecordedImpulse;
                explosions.add(new ExplosionDelivery(token, impulse));
                message = new ClientboundExplodePacket(packet.getX(), packet.getY(), packet.getZ(), packet.getPower(),
                        packet.getToBlow(), Vec3.ZERO);
            }
        } else if (!closed && message instanceof ClientboundSetEntityMotionPacket packet) {
            Vec3 impulse = Vec3.ZERO;
            for (ExplosionDelivery delivery : explosions)
                if (delivery.token.entityId == packet.getId() && !delivery.token.drainedOnWire)
                    impulse = impulse.add(delivery.impulse);
            if (impulse.lengthSqr() > 0)
                message = new ClientboundSetEntityMotionPacket(packet.getId(), new Vec3(packet.getXa() / 8000.0D,
                        packet.getYa() / 8000.0D, packet.getZa() / 8000.0D).subtract(impulse));
        }
        super.write(context, message, promise);
    }

    @Override
    public void channelRead(ChannelHandlerContext context, Object message) throws Exception {
        if (message instanceof ServerboundPlayerActionPacket packet
                && packet.getAction() == ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM) {
            context.fireChannelRead(new Routed(this, packet));
        } else if (message instanceof ServerboundMovePlayerPacket packet) {
            context.fireChannelRead(new Routed(this, packet));
        } else if (message instanceof ServerboundPlayerInputPacket packet) {
            context.fireChannelRead(new Routed(this, packet));
        } else if (message instanceof ServerboundPlayerCommandPacket packet
                && packet.getAction() == ServerboundPlayerCommandPacket.Action.START_SPRINTING) {
            context.fireChannelRead(new Routed(this, packet));
        } else super.channelRead(context, message);
    }

    @Override
    public void close() {
        closed = true;
        connection.channel().eventLoop().execute(() -> {
            explosions.clear();
            if (connection.channel().pipeline().context(this) != null) connection.channel().pipeline().remove(this);
        });
    }

    private record ExplosionDelivery(StanceExplosionImmunity.Delivery token, Vec3 impulse) { }

    private record Routed(ShieldReleaseGate gate, Packet<ServerGamePacketListener> original)
            implements Packet<ServerGamePacketListener> {
        @Override
        public void write(FriendlyByteBuf buffer) { original.write(buffer); }
        @Override
        public void handle(ServerGamePacketListener listener) {
            PacketUtils.ensureRunningOnSameThread(this, listener, gate.server);
            if (!gate.connection.isConnected()) return;
            if (!gate.closed && listener instanceof ServerGamePacketListenerImpl serverListener) {
                ServerPlayer player = serverListener.player;
                StanceExplosionImmunity.drain(player);
                if (original instanceof ServerboundPlayerActionPacket
                        && ShieldSpearEvents.deferRelease(player)) return;
                if (ShieldSpearEvents.isMovementLocked(player) || StanceEvents.isMovementLocked(player)) {
                    if (original instanceof ServerboundPlayerInputPacket input) {
                        ShieldMovementLock.clearInput(player);
                        new ServerboundPlayerInputPacket(0, 0, false, input.isShiftKeyDown()).handle(listener);
                        return;
                    }
                    if (original instanceof ServerboundPlayerCommandPacket) {
                        ShieldMovementLock.clearInput(player);
                        return;
                    }
                    if (original instanceof ServerboundMovePlayerPacket) {
                        ShieldMovementLock.handleMovement(player, () -> original.handle(listener));
                        return;
                    }
                }
            }
            original.handle(listener);
        }
    }
}
