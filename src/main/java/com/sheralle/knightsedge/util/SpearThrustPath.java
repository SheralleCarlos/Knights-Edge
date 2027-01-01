package com.sheralle.knightsedge.util;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Continuous SAT for a one-block rectangular cross-section translated along the server look ray. */
public final class SpearThrustPath {
    private static final double EPSILON = 1.0E-7D;
    private static final Vec3[] WORLD_AXES = {new Vec3(1, 0, 0), new Vec3(0, 1, 0), new Vec3(0, 0, 1)};

    private SpearThrustPath() { }

    public record Contact(LivingEntity target, double distance) { }

    public static List<Contact> targets(ServerPlayer player) {
        double reach = player.getEntityReach();
        Vec3 origin = player.getEyePosition(), forward = player.getLookAngle().normalize();
        if (!Double.isFinite(reach) || reach <= 0 || !Double.isFinite(forward.lengthSqr())
                || forward.lengthSqr() < 0.99D) return List.of();
        double yaw = Math.toRadians(player.getYRot());
        Vec3 right = new Vec3(Math.cos(yaw), 0, Math.sin(yaw));
        Vec3 up = forward.cross(right).normalize();
        Vec3 extent = new Vec3((Math.abs(right.x) + Math.abs(up.x)) * 0.5D,
                (Math.abs(right.y) + Math.abs(up.y)) * 0.5D,
                (Math.abs(right.z) + Math.abs(up.z)) * 0.5D);
        Vec3 end = origin.add(forward.scale(reach));
        AABB broad = new AABB(Math.min(origin.x, end.x) - extent.x - EPSILON,
                Math.min(origin.y, end.y) - extent.y - EPSILON,
                Math.min(origin.z, end.z) - extent.z - EPSILON,
                Math.max(origin.x, end.x) + extent.x + EPSILON,
                Math.max(origin.y, end.y) + extent.y + EPSILON,
                Math.max(origin.z, end.z) + extent.z + EPSILON);
        double stop = reach;
        for (VoxelShape shape : player.level().getBlockCollisions(player, broad)) {
            for (AABB block : shape.toAabbs()) {
                double contact = contact(origin, forward, right, up, block, stop);
                if (Double.isFinite(contact)) stop = Math.min(stop, Math.max(0, contact - EPSILON));
            }
        }
        List<Contact> contacts = new ArrayList<>();
        if (stop <= 0) return contacts;
        for (LivingEntity target : player.serverLevel().getEntitiesOfClass(LivingEntity.class, broad)) {
            double contact = contact(origin, forward, right, up, target.getBoundingBox(), stop);
            if (Double.isFinite(contact)) contacts.add(new Contact(target, contact));
        }
        contacts.sort(Comparator.comparingDouble(Contact::distance).thenComparing(c -> c.target().getUUID()));
        return contacts;
    }

    private static double contact(Vec3 origin, Vec3 forward, Vec3 right, Vec3 up, AABB box, double reach) {
        Vec3 relative = box.getCenter().subtract(origin);
        Vec3 half = new Vec3(box.getXsize(), box.getYsize(), box.getZsize()).scale(0.5D);
        double[] interval = {0, reach};
        for (Vec3 axis : WORLD_AXES) if (!overlap(axis, relative, half, forward, right, up, interval)) return Double.NaN;
        for (Vec3 axis : new Vec3[]{forward, right, up})
            if (!overlap(axis, relative, half, forward, right, up, interval)) return Double.NaN;
        for (Vec3 axis : WORLD_AXES) {
            if (!overlap(axis.cross(right), relative, half, forward, right, up, interval)
                    || !overlap(axis.cross(up), relative, half, forward, right, up, interval)) return Double.NaN;
        }
        return interval[0];
    }

    private static boolean overlap(Vec3 axis, Vec3 relative, Vec3 half, Vec3 forward,
                                   Vec3 right, Vec3 up, double[] interval) {
        if (axis.lengthSqr() < 1.0E-12D) return true;
        double radius = Math.abs(axis.x) * half.x + Math.abs(axis.y) * half.y + Math.abs(axis.z) * half.z
                + 0.5D * (Math.abs(axis.dot(right)) + Math.abs(axis.dot(up)));
        double center = axis.dot(relative), speed = axis.dot(forward);
        if (Math.abs(speed) < 1.0E-12D) return Math.abs(center) <= radius + EPSILON;
        double a = (center - radius) / speed, b = (center + radius) / speed;
        interval[0] = Math.max(interval[0], Math.min(a, b));
        interval[1] = Math.min(interval[1], Math.max(a, b));
        return interval[0] <= interval[1];
    }
}
