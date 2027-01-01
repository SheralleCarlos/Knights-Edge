package com.sheralle.knightsedge.client;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraftforge.client.event.ComputeFovModifierEvent;

import java.util.UUID;

/** Camera compensation only; movement attributes and server input restrictions are never changed. */
final class ShieldSpearFov {
    // D06 ShieldMovementLock's public attribute identity; no server event class is loaded here.
    private static final UUID LOCK_ID = UUID.fromString("d0600002-5b1e-4d70-9a55-534849454c44");
    private static final UUID STANCE_LOCK_ID = UUID.fromString("01f4c99c-7a01-4a20-922c-9f216eb11d05");

    private ShieldSpearFov() { }

    static void compensate(ComputeFovModifierEvent event) {
        Minecraft mc = Minecraft.getInstance();
        var player = event.getPlayer();
        if (player != mc.getCameraEntity()) return;
        AttributeInstance movement = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (movement == null || movement.getModifiers().stream().noneMatch(ShieldSpearFov::skillMovementControl)) return;
        float walking = player.getAbilities().getWalkingSpeed();
        if (!Float.isFinite(walking) || walking <= 0) return;
        AttributeInstance unlocked = new AttributeInstance(Attributes.MOVEMENT_SPEED, ignored -> { });
        unlocked.setBaseValue(movement.getBaseValue());
        for (var modifier : movement.getModifiers()) {
            if (!skillMovementControl(modifier)) unlocked.addTransientModifier(modifier);
        }
        // Match vanilla's float speed factor; a zero-speed lock still has a factor of .5.
        float lockedFactor = ((float) movement.getValue() / walking + 1) / 2;
        float unlockedFactor = ((float) unlocked.getValue() / walking + 1) / 2;
        if (!Float.isFinite(lockedFactor) || lockedFactor <= 0
                || !Float.isFinite(unlockedFactor) || unlockedFactor <= 0) return;
        // The event has already applied fovEffectScale. Correct its speed contribution before
        // GameRenderer smooths it, retaining natural use/flying factors and other listeners' delta.
        double correction = event.getFovModifier() * (unlockedFactor / lockedFactor - 1)
                * mc.options.fovEffectScale().get();
        float result = (float) (event.getNewFovModifier() + correction);
        if (Float.isFinite(result) && result > 0) event.setNewFovModifier(result);
    }

    private static boolean skillMovementControl(AttributeModifier modifier) {
        return (modifier.getId().equals(LOCK_ID) || modifier.getId().equals(STANCE_LOCK_ID))
                && modifier.getOperation() == AttributeModifier.Operation.MULTIPLY_TOTAL
                && Double.isFinite(modifier.getAmount()) && modifier.getAmount() < 0;
    }
}
