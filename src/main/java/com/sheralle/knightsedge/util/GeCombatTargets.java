package com.sheralle.knightsedge.util;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Server-current Ge cone selection shared by ordinary stages and the fixed heavy smash. */
public final class GeCombatTargets {
    private static final double EPSILON = 1.0E-9D;
    private static final double VERTICAL_HALF_ARC_RADIANS = Math.toRadians(38.0D);
    private static final double CLOSE_RANGE_COS = Math.cos(Math.toRadians(28.0D));

    private GeCombatTargets() { }

    public record Target(LivingEntity entity, double falloff, double distance) { }

    public static List<Target> targets(ServerPlayer player) {
        double reach = player.getEntityReach();
        Vec3 origin = player.getEyePosition();
        Vec3 forward = player.getLookAngle().normalize();
        if (!Double.isFinite(reach) || reach <= 0.0D || !finite(forward) || forward.lengthSqr() < 0.99D)
            return List.of();
        Vec3 end = origin.add(forward.scale(reach));
        double halfWidth = GeCombatMath.ARC_WIDTH_AT_MAX_REACH * 0.5D;
        AABB search = new AABB(origin, end).inflate(halfWidth + 1.0D, 2.0D, halfWidth + 1.0D);
        List<Target> result = new ArrayList<>();
        for (LivingEntity target : player.serverLevel().getEntitiesOfClass(LivingEntity.class, search)) {
            if (!targetAllowed(player, target) || !player.canReach(target, 0.0D)) continue;
            AABB box = target.getBoundingBox();
            // Project onto the closest point on the target's vertical span so overhead smashes
            // don't miss shorter mobs or lose ~88% damage when aiming at a tall mob's upper chest.
            double tRay = Math.max(0.0D, Math.min(reach, box.getCenter().subtract(origin).dot(forward)));
            Vec3 rayPoint = origin.add(forward.scale(tRay));
            double closestX = Math.max(box.minX, Math.min(box.maxX, rayPoint.x));
            double closestY = Math.max(box.minY, Math.min(box.maxY, rayPoint.y));
            double closestZ = Math.max(box.minZ, Math.min(box.maxZ, rayPoint.z));
            Vec3 offset = new Vec3(closestX - origin.x, closestY - origin.y, closestZ - origin.z);
            double distance = offset.length();
            if (!Double.isFinite(distance) || distance <= EPSILON) continue;
            // Lateral cone uses exact ARC_WIDTH_AT_MAX_REACH; vertical uses overhead slam tolerance.
            Vec3 flatFwd = new Vec3(forward.x, 0.0D, forward.z);
            Vec3 flatOff = new Vec3(offset.x, 0.0D, offset.z);
            double lateralFalloff;
            if (flatFwd.lengthSqr() < 1.0E-6D || flatOff.lengthSqr() < 1.0E-6D) {
                lateralFalloff = GeCombatMath.coneFalloff(forward.dot(offset.scale(1.0D / distance)), reach);
            } else {
                double horizDot = flatFwd.normalize().dot(flatOff.normalize());
                lateralFalloff = GeCombatMath.coneFalloff(horizDot, reach);
                // Prevent point-blank whiffs on targets hugging the player slightly off exact eye line.
                if (lateralFalloff <= 0.0D && distance < 2.2D && horizDot >= CLOSE_RANGE_COS) {
                    lateralFalloff = Math.max(0.55D, (horizDot - CLOSE_RANGE_COS) / (1.0D - CLOSE_RANGE_COS));
                }
                double pitchTarget = Math.atan2(offset.y, flatOff.length());
                double pitchLook = Math.atan2(forward.y, flatFwd.length());
                if (Math.abs(pitchTarget - pitchLook) > VERTICAL_HALF_ARC_RADIANS) lateralFalloff = 0.0D;
            }
            if (lateralFalloff > 0.0D) result.add(new Target(target, lateralFalloff, distance));
        }
        result.sort(Comparator.comparingDouble(Target::distance).thenComparing(target -> target.entity().getUUID()));
        return result;
    }

    public static boolean targetAllowed(ServerPlayer player, LivingEntity target) {
        if (target == player || target.level() != player.level() || !target.isAlive() || target.isRemoved()
                || target.isSpectator() || !target.isAttackable()
                || target.isInvulnerableTo(player.damageSources().playerAttack(player))
                || player.isAlliedTo(target) || target.isAlliedTo(player) || !player.hasLineOfSight(target)) return false;
        if (target instanceof OwnableEntity ownable && ownable.getOwner() != null
                && (ownable.getOwner() == player || player.isAlliedTo(ownable.getOwner()))) return false;
        return !(target instanceof Player other) || player.server.isPvpAllowed()
                && player.canHarmPlayer(other) && !other.getAbilities().invulnerable;
    }

    private static boolean finite(Vec3 value) {
        return Double.isFinite(value.x) && Double.isFinite(value.y) && Double.isFinite(value.z);
    }
}
