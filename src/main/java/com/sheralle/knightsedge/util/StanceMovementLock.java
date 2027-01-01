package com.sheralle.knightsedge.util;

import com.mojang.logging.LogUtils;
import com.sheralle.knightsedge.event.StanceEvents;
import net.minecraft.network.protocol.game.ClientboundUpdateAttributesPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraftforge.common.ForgeMod;

import java.util.ArrayList;

/** Stance-only lifecycle lock. Does not alter the independently accepted shield-thrust lock. */
public final class StanceMovementLock {
    private StanceMovementLock() { }

    public static void update(ServerPlayer player, boolean active) {
        ArrayList<AttributeInstance> changed = new ArrayList<>();
        set(player.getAttribute(Attributes.MOVEMENT_SPEED), active, -1, AttributeModifier.Operation.MULTIPLY_TOTAL, changed);
        set(player.getAttribute(ForgeMod.SWIM_SPEED.get()), active, -1, AttributeModifier.Operation.MULTIPLY_TOTAL, changed);
        set(player.getAttribute(Attributes.KNOCKBACK_RESISTANCE), active, 1, AttributeModifier.Operation.ADDITION, changed);
        if (active) ShieldMovementLock.clearInput(player);
        if (changed.isEmpty()) return;
        ClientboundUpdateAttributesPacket packet = new ClientboundUpdateAttributesPacket(player.getId(), changed);
        try { player.serverLevel().getChunkSource().broadcastAndSend(player, packet); }
        catch (RuntimeException error) { LogUtils.getLogger().warn("Stance movement attribute broadcast failed", error); }
        try {
            if (player.connection != null && player.connection.connection.isConnected()) player.connection.send(packet);
        } catch (RuntimeException error) {
            LogUtils.getLogger().warn("Stance movement owner sync failed", error);
        }
    }

    private static void set(AttributeInstance attribute, boolean active, double amount,
                            AttributeModifier.Operation operation, ArrayList<AttributeInstance> changed) {
        if (attribute == null) return;
        AttributeModifier old = attribute.getModifier(StanceEvents.SPEED_MODIFIER_ID);
        if (active && (old == null || old.getAmount() != amount || old.getOperation() != operation)) {
            if (old != null) attribute.removeModifier(StanceEvents.SPEED_MODIFIER_ID);
            attribute.addTransientModifier(new AttributeModifier(StanceEvents.SPEED_MODIFIER_ID,
                    "Stance lifecycle movement/knockback lock", amount, operation));
            changed.add(attribute);
        } else if (!active && old != null) {
            attribute.removeModifier(StanceEvents.SPEED_MODIFIER_ID);
            changed.add(attribute);
        }
    }
}
