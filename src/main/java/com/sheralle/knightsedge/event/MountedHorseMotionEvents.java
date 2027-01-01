package com.sheralle.knightsedge.event;

import com.sheralle.knightsedge.KnightsEdge;
import com.sheralle.knightsedge.item.SpearItem;
import com.sheralle.knightsedge.network.MountedChargeNetwork;
import com.sheralle.knightsedge.util.SpearChargeControl;
import com.sheralle.knightsedge.util.SpearCombatMath;
import com.sheralle.knightsedge.util.SpearSkillParameters;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.horse.Horse;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Shared-API hook at vanilla's local vehicle physics owner; no Minecraft/client class loading. */
@Mod.EventBusSubscriber(modid = KnightsEdge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class MountedHorseMotionEvents {
    private static final Map<UUID, Sample> RECEIVED = new HashMap<>();
    private static Level world;
    private static long clock;

    private MountedHorseMotionEvents() { }

    /** Called only by the S2C status handler, on its main thread. */
    public static void acceptStatus(MountedChargeNetwork.Status status) {
        if (status.phase() == MountedChargeNetwork.Phase.END || status.phase() == MountedChargeNetwork.Phase.CANCEL) {
            RECEIVED.remove(status.playerId());
        } else {
            Sample previous = RECEIVED.get(status.playerId());
            if (previous == null || status.sequence() >= previous.status.sequence()) {
                RECEIVED.put(status.playerId(), new Sample(status, clock));
            }
        }
    }

    @SubscribeEvent
    public static void onTick(TickEvent.PlayerTickEvent event) {
        Player player = event.player;
        if (event.phase != TickEvent.Phase.END || !player.level().isClientSide() || !player.isLocalPlayer()) return;
        if (world != player.level()) {
            if (world != null) RECEIVED.clear();
            world = player.level();
        }
        clock++;
        RECEIVED.values().removeIf(sample -> clock - sample.received > 30);
        Sample sample = RECEIVED.get(player.getUUID());
        if (sample == null || !player.isAlive() || player.isSpectator() || player.isUsingItem()
                || player.containerMenu != player.inventoryMenu
                || !(player.getMainHandItem().getItem() instanceof SpearItem)
                || !(player.getVehicle() instanceof Horse horse) || !horse.isAlive()
                || horse.getControllingPassenger() != player || !horse.isControlledByLocalInstance()) return;
        MountedChargeNetwork.Status status = sample.status;
        if (!status.dimension().equals(player.level().dimension().location())
                || !horse.getUUID().equals(status.mountId()) || horse.getId() != status.mountEntityId()) return;
        long duration = switch (status.phase()) {
            case CHARGE_UP -> SpearSkillParameters.CHARGE_UP_TICKS;
            case THRUST_DELAY -> SpearSkillParameters.CHARGE_THRUST_DELAY_TICKS;
            case THRUST -> SpearSkillParameters.CHARGE_THRUST_TICKS;
            case RECOVER -> SpearSkillParameters.CHARGE_RECOVERY_TICKS;
            case RESTORE -> SpearSkillParameters.CHARGE_REST_BRIDGE_TICKS;
            default -> 0;
        };
        long elapsed = status.serverTick() - status.phaseStartTick() + clock - sample.received - 1;
        if (elapsed < 0 || elapsed >= duration) return;
        var speed = horse.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null && speed.getModifier(SpearChargeControl.SPEED_LOCK_ID) != null) return;
        Vec3 forward = SpearCombatMath.normalizeHorizontal(horse.getLookAngle());
        // 0.5 blocks/s^2 / (20 ticks/s)^2. Add, do not replace ordinary steering or Y velocity.
        horse.setDeltaMovement(horse.getDeltaMovement().add(
                forward.scale(SpearSkillParameters.HORSE_FREE_PHASE_ACCELERATION)));
    }

    private record Sample(MountedChargeNetwork.Status status, long received) { }
}
