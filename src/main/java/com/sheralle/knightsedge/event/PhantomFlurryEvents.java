package com.sheralle.knightsedge.event;

import com.sheralle.knightsedge.config.KnightsEdgeConfig;
import com.sheralle.knightsedge.damage.ActiveSkillDamageTypes;
import com.sheralle.knightsedge.item.GeItem;
import com.sheralle.knightsedge.item.SpearItem;
import com.sheralle.knightsedge.network.PhantomFlurryNetwork;
import com.sheralle.knightsedge.registry.ModSounds;
import com.sheralle.knightsedge.util.PlayerMotionTracker;
import com.sheralle.knightsedge.util.SpearCombatMath;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/** Server-authoritative Spear exclusive Shift+RMB skill: Phantom Flurry (rapid 3-hit piercing combo). */
public final class PhantomFlurryEvents {
    private static final int[] HIT_TICKS = {6, 10, 15};
    private static final double[] HIT_REACH = {5.8D, 6.0D, 6.4D};
    private static final double[] HIT_WEIGHTS = {0.55D, 0.65D, 0.95D};
    private static final double TUBE_HALF_WIDTH = 0.95D;

    private static final Map<UUID, Session> ACTIVE = new HashMap<>();
    private final PlayerMotionTracker motion = new PlayerMotionTracker(5);
    private final Map<UUID, Long> readyAt = new HashMap<>();

    public static boolean isExecuting(Player player) {
        return player != null && ACTIVE.containsKey(player.getUUID());
    }

    @SubscribeEvent
    public void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.player.level().isClientSide()) return;
        motion.record(event.player, event.player.level().getGameTime());
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || ACTIVE.isEmpty()) return;
        Iterator<Map.Entry<UUID, Session>> it = ACTIVE.entrySet().iterator();
        while (it.hasNext()) {
            Session s = it.next().getValue();
            ServerPlayer p = s.player;
            if (!p.isAlive() || p.isRemoved() || p.isPassenger() || p.isFallFlying()
                    || p.getInventory().selected != s.slot
                    || !(p.getMainHandItem().getItem() instanceof SpearItem)
                    || p.getMainHandItem().getItem() instanceof GeItem) {
                it.remove();
                continue;
            }
            s.age++;
            for (int i = 0; i < HIT_TICKS.length; i++) {
                if (s.age == HIT_TICKS[i]) {
                    performThrust(s, i);
                }
            }
            if (s.age >= PhantomFlurryNetwork.TOTAL_TICKS) {
                it.remove();
            }
        }
    }

    @SubscribeEvent
    public void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.getEntity().getUUID();
        ACTIVE.remove(id);
        readyAt.remove(id);
    }

    public void handleCast(ServerPlayer player) {
        if (!player.isAlive() || player.isSpectator() || player.isSleeping()
                || player.isPassenger() || player.isFallFlying()) return;
        if (StanceEvents.blocksOtherSkills(player) || SpearThrustEvents.isExecuting(player)
                || ACTIVE.containsKey(player.getUUID())) return;
        ItemStack stack = player.getMainHandItem();
        if (!(stack.getItem() instanceof SpearItem) || stack.getItem() instanceof GeItem) return;

        long now = player.level().getGameTime();
        long ready = readyAt.getOrDefault(player.getUUID(), 0L);
        if (now < ready) {
            return;
        }
        int cooldown = Math.max(20, KnightsEdgeConfig.COMMON_SPEC.isLoaded()
                ? KnightsEdgeConfig.SPEAR_PHANTOM_FLURRY_COOLDOWN_TICKS.get() : 80);
        readyAt.put(player.getUUID(), now + cooldown);
        player.getCooldowns().addCooldown(stack.getItem(), cooldown);
        player.resetAttackStrengthTicker();

        // Cleanly hand off any active ground Phalanx brace (RLMB upgrade -> Phantom Flurry).
        SpearActiveSkillEvents.cancelPhalanxForFlurry(player);
        ACTIVE.put(player.getUUID(), new Session(player, player.getInventory().selected, stack.copy()));
        PhantomFlurryNetwork.broadcast(player);
    }

    private void performThrust(Session s, int index) {
        ServerPlayer player = s.player;
        ServerLevel level = player.serverLevel();
        long now = level.getGameTime();
        boolean finisher = index == 2;
        double reach = HIT_REACH[index];
        double scale = KnightsEdgeConfig.COMMON_SPEC.isLoaded()
                ? KnightsEdgeConfig.SPEAR_PHANTOM_FLURRY_DAMAGE_SCALE.get() : 1.0D;
        double ratio = HIT_WEIGHTS[index] * Math.max(0.1D, scale);

        Vec3 eye = player.getEyePosition();
        Vec3 dir = player.getLookAngle().normalize();
        Vec3 end = eye.add(dir.scale(reach));
        ModSounds.play(level, player.blockPosition(), ModSounds.SPEAR_FLURRY_THRUST, SoundSource.PLAYERS,
                finisher ? 1.0F : 0.86F, finisher ? 0.92F : 1.00F + index * 0.12F);
        if (finisher) {
            ModSounds.play(level, player.blockPosition(), ModSounds.SPEAR_THRUST_SWING, SoundSource.PLAYERS, 0.40F, 1.04F);
        }

        AABB search = new AABB(eye, end).inflate(TUBE_HALF_WIDTH + 0.6D);
        DamageSource source = ActiveSkillDamageTypes.phantomFlurry(player, eye);
        Vec3 playerMotion = motion.getBestRecentMotion(player, now);
        double baseAttack = player.getAttributeValue(Attributes.ATTACK_DAMAGE);
        for (LivingEntity target : level.getEntitiesOfClass(LivingEntity.class, search)) {
            if (target == player || !target.isAlive() || target.isSpectator()) continue;
            if (target instanceof Player other && (!player.server.isPvpAllowed() || !player.canHarmPlayer(other)
                    || other.getAbilities().invulnerable)) continue;
            Vec3 center = target.getBoundingBox().getCenter();
            Vec3 to = center.subtract(eye);
            double along = to.dot(dir);
            if (along < -target.getBbWidth() * 0.5D || along > reach + target.getBbWidth() * 0.5D) continue;
            double perpSq = to.subtract(dir.scale(along)).lengthSqr();
            double radius = TUBE_HALF_WIDTH + target.getBbWidth() * 0.5D;
            if (perpSq > radius * radius) continue;

            if (target.isDamageSourceBlocked(source)) {
                if (finisher && target instanceof Player targetPlayer) {
                    targetPlayer.disableShield(true);
                    level.playSound(null, target.getX(), target.getY(), target.getZ(),
                            SoundEvents.SHIELD_BREAK, SoundSource.PLAYERS, 0.9F, 1.0F);
                } else {
                    continue;
                }
            }

            Vec3 targetMotion = target instanceof Player targetPlayer
                    ? motion.getBestRecentMotion(targetPlayer, now)
                    : SpearCombatMath.computeMotion3D(target);
            Vec3 attackDir = SpearCombatMath.computeAttackLineDirection(eye, center, dir);
            double relSpeed = SpearCombatMath.computeRelativeSpeed3D(attackDir, playerMotion, targetMotion);
            double kinetic = SpearCombatMath.computeKineticMultiplier(relSpeed);
            float damage = (float) (baseAttack * ratio * kinetic);
            float before = target.getHealth() + target.getAbsorptionAmount();
            // Reset brief i-frames between the 3 rapid combo thrusts so all 3 hits register cleanly!
            target.invulnerableTime = 0;
            if (Float.isFinite(damage) && damage > 0.0F && target.hurt(source, damage)
                    && target.getHealth() + target.getAbsorptionAmount() < before) {
                target.setLastHurtByPlayer(player);
                ModSounds.play(level, target.blockPosition(), ModSounds.SPEAR_THRUST_HIT, SoundSource.PLAYERS,
                        finisher ? 0.95F : 0.78F, finisher ? 0.94F : 1.04F + index * 0.08F);
                SpearCombatEvents.recordKineticFeedback(player, (float) (baseAttack * ratio), damage, kinetic, relSpeed);
                SpearPoisonEvents.afterSkillDamage(player, target, player.getMainHandItem(), before);
                target.knockback(finisher ? 1.15D : 0.25D, -dir.x, -dir.z);
                target.hurtMarked = true;
            }
        }
    }

    private static final class Session {
        final ServerPlayer player;
        final int slot;
        final ItemStack snapshot;
        int age;
        Session(ServerPlayer player, int slot, ItemStack snapshot) {
            this.player = player;
            this.slot = slot;
            this.snapshot = snapshot;
        }
    }
}
