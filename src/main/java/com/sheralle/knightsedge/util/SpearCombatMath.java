package com.sheralle.knightsedge.util;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

public final class SpearCombatMath {
    private static final double EPSILON = 1.0E-6D;
    // Minecraft server resting gravity delta applied every tick to grounded entities.
    public static final double VANILLA_GROUND_GRAVITY_Y = -0.0784D;
    private static final double GROUND_GRAVITY_TOLERANCE = 0.002D;

    private SpearCombatMath() {
    }

    public static double computeSpeed3D(Vec3 motion) {
        if (!isFinite(motion)) {
            return 0.0D;
        }
        return motion.length();
    }

    public static double computeHorizontalSpeed(Entity entity) {
        return computeHorizontalSpeed(computeHorizontalMotion(entity));
    }

    public static double computeHorizontalSpeed(Vec3 horizontalMotion) {
        return Math.sqrt(horizontalMotion.x * horizontalMotion.x + horizontalMotion.z * horizontalMotion.z);
    }

    /** True 3D attacker->target unit vector (falls back to lookAngle if overlapping). */
    public static Vec3 computeAttackLineDirection(Vec3 attackerPos, Vec3 targetPos, Vec3 fallbackLook) {
        if (isFinite(attackerPos) && isFinite(targetPos)) {
            Vec3 line = targetPos.subtract(attackerPos);
            if (line.lengthSqr() > EPSILON) {
                return line.normalize();
            }
        }
        return isFinite(fallbackLook) && fallbackLook.lengthSqr() > EPSILON ? fallbackLook.normalize() : Vec3.ZERO;
    }

    /** Full 3-axis signed relative speed along the true 3D attack axis (positive = closing in). */
    public static double computeRelativeSpeed3D(Vec3 direction3D, Vec3 playerMotion3D, Vec3 targetMotion3D) {
        if (!isFinite(direction3D) || !isFinite(playerMotion3D) || !isFinite(targetMotion3D)) {
            return 0.0D;
        }
        if (direction3D.lengthSqr() <= EPSILON) {
            return 0.0D;
        }
        Vec3 relative = playerMotion3D.subtract(targetMotion3D);
        double speed = relative.dot(direction3D.normalize());
        return Double.isFinite(speed) ? speed : 0.0D;
    }

    /** Pure double overload for direct unit testing without allocating MC entities. */
    public static double computeRelativeSpeed3D(double dirX, double dirY, double dirZ,
                                                double px, double py, double pz,
                                                double tx, double ty, double tz) {
        return computeRelativeSpeed3D(new Vec3(dirX, dirY, dirZ), new Vec3(px, py, pz), new Vec3(tx, ty, tz));
    }

    public static double computeForwardRelativeSpeed(Player player, Entity target) {
        return computeRelativeSpeed3D(player.getLookAngle(), computeMotion3D(player), computeMotion3D(target));
    }

    public static double computeForwardRelativeSpeed(Vec3 look, Vec3 playerMotion, Vec3 targetMotion) {
        return computeRelativeSpeed3D(look, playerMotion, targetMotion);
    }

    /** Strip vanilla grounded resting gravity residual (-0.0784/tick) so it never hides slow movement or breaks fallback. */
    public static Vec3 filterMotionResidual(Vec3 movementDelta, boolean onGround) {
        if (!isFinite(movementDelta)) {
            return Vec3.ZERO;
        }
        if (onGround && Math.abs(movementDelta.y - VANILLA_GROUND_GRAVITY_Y) <= GROUND_GRAVITY_TOLERANCE) {
            return new Vec3(movementDelta.x, 0.0D, movementDelta.z);
        }
        return movementDelta;
    }

    public static Vec3 selectBestMotion3D(Vec3 positionDelta, Vec3 rawMovementDelta, boolean onGround) {
        Vec3 safePos = isFinite(positionDelta) ? positionDelta : Vec3.ZERO;
        Vec3 filteredMove = filterMotionResidual(rawMovementDelta, onGround);
        return filteredMove.lengthSqr() > safePos.lengthSqr() ? filteredMove : safePos;
    }

    public static Vec3 computeMotion3D(Entity entity) {
        if (entity == null) {
            return Vec3.ZERO;
        }
        Entity carrier = entity.isPassenger() ? entity.getRootVehicle() : entity;
        Vec3 positionDelta = new Vec3(
                carrier.getX() - carrier.xo,
                carrier.getY() - carrier.yo,
                carrier.getZ() - carrier.zo
        );
        return selectBestMotion3D(positionDelta, carrier.getDeltaMovement(), carrier.onGround());
    }

    public static Vec3 computeHorizontalMotion(Entity entity) {
        Vec3 motion = computeMotion3D(entity);
        return new Vec3(motion.x, 0.0D, motion.z);
    }

    public static Vec3 normalizeHorizontal(Vec3 vector) {
        Vec3 horizontal = new Vec3(vector.x, 0.0D, vector.z);
        if (horizontal.lengthSqr() <= EPSILON) {
            return Vec3.ZERO;
        }
        return horizontal.normalize();
    }

    public static boolean isFinite(Vec3 vector) {
        return vector != null
                && Double.isFinite(vector.x)
                && Double.isFinite(vector.y)
                && Double.isFinite(vector.z);
    }

    public static double computeKineticMultiplier(double relativeSpeed) {
        if (!Double.isFinite(relativeSpeed) || relativeSpeed <= 0.0D) {
            return SpearConstants.KINETIC_MIN_MULTIPLIER;
        }
        // Kinetic curve (baseline <= 0 is 0.95x):
        //   v <= 0.0  -> 0.95x (retreating / stationary)
        //   0..0.10   -> smooth ramp 0.95x -> 1.00x (slope 0.5, breaks even at 0.10 b/t!)
        //   v > 0.10  -> 1.00x + ((v - 0.10) / 0.20) * 0.10x (collinear slope 0.5, spear sprint ~0.25 -> 1.075x)
        //   clamped to [0.95x, 2.40x] (caps at v = 2.90 b/t).
        if (relativeSpeed <= SpearConstants.KINETIC_BASE_SPEED) {
            double t = relativeSpeed / SpearConstants.KINETIC_BASE_SPEED;
            return clamp(
                    SpearConstants.KINETIC_MIN_MULTIPLIER
                            + t * (SpearConstants.KINETIC_BASE_MULTIPLIER - SpearConstants.KINETIC_MIN_MULTIPLIER),
                    SpearConstants.KINETIC_MIN_MULTIPLIER,
                    SpearConstants.KINETIC_MAX_MULTIPLIER
            );
        }

        double excess = relativeSpeed - SpearConstants.KINETIC_BASE_SPEED;
        double multiplier = SpearConstants.KINETIC_BASE_MULTIPLIER
                + (excess / SpearConstants.KINETIC_STEP_SPEED) * SpearConstants.KINETIC_STEP_BONUS;

        return clamp(multiplier, SpearConstants.KINETIC_MIN_MULTIPLIER, SpearConstants.KINETIC_MAX_MULTIPLIER);
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
