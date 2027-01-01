package com.sheralle.knightsedge.util;

import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketUtils;
import net.minecraft.network.protocol.game.ClientboundMoveVehiclePacket;
import net.minecraft.network.protocol.game.ClientboundPingPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateAttributesPacket;
import net.minecraft.network.protocol.game.ServerGamePacketListener;
import net.minecraft.network.protocol.game.ServerboundMoveVehiclePacket;
import net.minecraft.network.protocol.game.ServerboundPongPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/** New, narrowly scoped vehicle authority boundary; no custom wire protocol. */
public final class SpearChargeControl {
    public static final UUID SPEED_LOCK_ID = UUID.fromString("63251c2b-8f54-4697-b1d3-d06000000006");
    private static final String HANDLER_NAME = "knights_edge_spear_charge_control";

    private SpearChargeControl() { }

    /** Server-thread lease. Never changes base values, AI, or other modifiers. */
    public static final class SpeedLease implements AutoCloseable {
        private final ServerPlayer rider;
        private final Entity mount;
        private final AttributeInstance speed;
        private final AttributeModifier modifier;
        private boolean closed;

        public SpeedLease(ServerPlayer rider, Entity mount) {
            this.rider = rider;
            this.mount = mount;
            speed = mount instanceof LivingEntity living ? living.getAttribute(Attributes.MOVEMENT_SPEED) : null;
            modifier = new AttributeModifier(SPEED_LOCK_ID, "Spear charge input lock", -1.0D,
                    AttributeModifier.Operation.MULTIPLY_TOTAL);
            if (speed != null) {
                if (speed.getModifier(SPEED_LOCK_ID) != null) {
                    throw new IllegalStateException("Spear charge already owns mount speed");
                }
                speed.addTransientModifier(modifier);
                try {
                    syncSpeed();
                } catch (RuntimeException exception) {
                    speed.removeModifier(SPEED_LOCK_ID);
                    throw exception;
                }
            }
        }

        private void syncSpeed() {
            ClientboundUpdateAttributesPacket packet = new ClientboundUpdateAttributesPacket(
                    mount.getId(), List.of(speed));
            if (mount.level() instanceof ServerLevel level) {
                level.getChunkSource().broadcastAndSend(mount, packet);
            }
            if (rider.connection.connection.isConnected() && rider.level() == mount.level()) {
                rider.connection.send(packet);
            }
        }

        public boolean hasAttributeControl() {
            return speed != null;
        }

        @Override
        public void close() {
            if (closed) return;
            closed = true;
            if (speed != null && speed.getModifier(SPEED_LOCK_ID) == modifier) {
                speed.removeModifier(SPEED_LOCK_ID);
                syncSpeed();
            }
        }
    }

    /**
     * Installed at login. Wrapping BEFORE vanilla scheduling is essential: a packet
     * decoded before activation can otherwise execute after activation on the server.
     * All world/lease decisions happen inside RoutedPacket.handle on the server thread.
     */
    public static final class VehicleGate extends ChannelInboundHandlerAdapter implements AutoCloseable {
        private final MinecraftServer server;
        private final Connection connection;
        private volatile boolean installed;
        private volatile boolean closed;
        private volatile long epoch;
        private boolean active;
        private Entity controlledVehicle;
        private ServerboundMoveVehiclePacket pendingVertical;
        private Integer fenceId;
        private int nextFenceId = ThreadLocalRandom.current().nextInt();
        private boolean acknowledged;
        private boolean resumeAfterFence;

        public VehicleGate(ServerPlayer rider) {
            server = rider.server;
            connection = rider.connection.connection;
            connection.channel().eventLoop().execute(() -> {
                if (closed || !connection.isConnected()) return;
                ChannelHandlerContext vanilla = connection.channel().pipeline().context(connection);
                if (vanilla != null && connection.channel().pipeline().get(HANDLER_NAME) == null) {
                    connection.channel().pipeline().addBefore(vanilla.name(), HANDLER_NAME, this);
                }
            });
        }

        @Override
        public void handlerAdded(ChannelHandlerContext context) {
            installed = true;
        }

        @Override
        public void handlerRemoved(ChannelHandlerContext context) {
            installed = false;
        }

        public boolean isFor(ServerPlayer player) {
            return connection == player.connection.connection && !closed;
        }

        public boolean ready() {
            return installed && !closed && connection.isConnected();
        }

        public void begin(Entity mount) {
            epoch++;
            active = true;
            controlledVehicle = mount;
            pendingVertical = null;
            acknowledged = false;
            fenceId = null;
            resumeAfterFence = false;
        }

        public void synchronize(Entity mount) {
            if (!connection.isConnected()) return;
            connection.send(new ClientboundMoveVehiclePacket(mount));
        }

        /** Ordered final pose -> Ping -> client Pong drains earlier vehicle packets. */
        public void finishMovement(Entity mount) {
            finishMovement(mount, false);
        }

        public void finishMovement(Entity mount, boolean resumeAfterFence) {
            if (fenceId != null) return;
            this.resumeAfterFence = resumeAfterFence;
            pendingVertical = null;
            synchronize(mount);
            fenceId = ++nextFenceId;
            connection.send(new ClientboundPingPacket(fenceId));
        }

        public boolean acknowledged() {
            return acknowledged;
        }

        /** Call once at ServerTick.END, BEFORE forced motion, after vanilla connection.tick. */
        public void applyPendingVertical(ServerPlayer rider) {
            ServerboundMoveVehiclePacket packet = pendingVertical;
            pendingVertical = null;
            if (active && packet != null && controlledVehicle != null && !controlledVehicle.isRemoved()
                    && rider.getVehicle() == controlledVehicle
                    && controlledVehicle.getControllingPassenger() == rider) {
                // Vanilla refreshed vehicleLastGoodX/Z during connection.tick. Calling this
                // directly from the inbound task would replay the previous forced X/Z delta!
                new VerticalVehiclePacket(controlledVehicle, packet).handle(rider.connection);
            }
        }

        public void release() {
            active = false;
            controlledVehicle = null;
            pendingVertical = null;
            fenceId = null;
            acknowledged = false;
            resumeAfterFence = false;
            epoch++;
        }

        @Override
        public void channelRead(ChannelHandlerContext context, Object message) throws Exception {
            if (message instanceof ServerboundMoveVehiclePacket packet) {
                context.fireChannelRead(new RoutedPacket(this, packet, epoch));
            } else if (message instanceof ServerboundPongPacket packet) {
                context.fireChannelRead(new RoutedPacket(this, packet, epoch));
            } else {
                super.channelRead(context, message);
            }
        }

        private void handle(Packet<ServerGamePacketListener> packet, long receivedEpoch,
                            ServerGamePacketListener listener) {
            if (!connection.isConnected() || closed) return;
            if (packet instanceof ServerboundPongPacket pong) {
                if (active && fenceId != null && pong.getId() == fenceId) {
                    acknowledged = true;
                    if (resumeAfterFence) {
                        active = false;
                        controlledVehicle = null;
                        pendingVertical = null;
                        // Keep this epoch: ordered post-Pong packets are already fresh and may
                        // have been decoded before this server task processed the fence.
                    }
                    return;
                }
                packet.handle(listener);
                return;
            }
            if (receivedEpoch != epoch) return;
            if (active) {
                if (packet instanceof ServerboundMoveVehiclePacket vehiclePacket
                        && listener instanceof ServerGamePacketListenerImpl serverListener
                        && controlledVehicle != null && !controlledVehicle.isRemoved()
                        && serverListener.player.getVehicle() == controlledVehicle
                        && controlledVehicle.getControllingPassenger() == serverListener.player) {
                    // Coalesce to one validated vertical move per tick; never accept client X/Z.
                    pendingVertical = vehiclePacket;
                }
                return;
            }
            packet.handle(listener);
        }

        @Override
        public void close() {
            release();
            closed = true;
            connection.channel().eventLoop().execute(() -> {
                if (connection.channel().pipeline().context(this) != null) {
                    connection.channel().pipeline().remove(this);
                }
            });
        }
    }

    private static final class VerticalVehiclePacket extends ServerboundMoveVehiclePacket {
        private final ServerboundMoveVehiclePacket original;

        private VerticalVehiclePacket(Entity mount, ServerboundMoveVehiclePacket original) {
            super(mount);
            this.original = original;
        }

        @Override
        public double getY() {
            return original.getY();
        }

        @Override
        public float getYRot() {
            return original.getYRot();
        }

        @Override
        public float getXRot() {
            return original.getXRot();
        }
    }

    /** In-memory scheduling wrapper only: never registered or written to the wire. */
    private record RoutedPacket(VehicleGate gate, Packet<ServerGamePacketListener> original,
                                long receivedEpoch) implements Packet<ServerGamePacketListener> {
        @Override
        public void write(FriendlyByteBuf buffer) {
            original.write(buffer);
        }

        @Override
        public void handle(ServerGamePacketListener listener) {
            PacketUtils.ensureRunningOnSameThread(this, listener, gate.server);
            gate.handle(original, receivedEpoch, listener);
        }
    }
}
