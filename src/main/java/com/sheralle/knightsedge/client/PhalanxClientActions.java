package com.sheralle.knightsedge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.sheralle.knightsedge.item.SpearItem;
import com.sheralle.knightsedge.network.PhalanxNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import com.sheralle.knightsedge.client.SuppliedSpearPlayerModel.Snapshot;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.HitResult;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.common.ToolActions;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import org.lwjgl.glfw.GLFW;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.IdentityHashMap;

/** Held ground-phalanx intent and cosmetics. Damage/session authority stays in D06. */
public final class PhalanxClientActions {
    private static final Map<UUID, Visual> VISUALS = new HashMap<>();
    private static final Map<UUID, Long> ENDED = new HashMap<>();
    private static final Map<UUID, Integer> ACTORS = new HashMap<>();
    private static final Map<UUID, Progress> PROGRESS = new HashMap<>();
    private static final Map<UUID, PhalanxNetwork.Status> AUTHORITY = new HashMap<>();
    private static final HumanoidModel.ArmPose POSE = HumanoidModel.ArmPose.create(
            "KNIGHTS_EDGE_PHALANX", true, PhalanxClientActions::poseArms);
    private static final HumanoidModel.ArmPose IDLE_POSE = HumanoidModel.ArmPose.create(
            "KNIGHTS_EDGE_SPEAR_IDLE", false, PhalanxClientActions::poseArms);
    private static final float RETRACT_TICKS = 14.8F;
    private static final Map<ModelPart, Snapshot> RESTORE = new IdentityHashMap<>();
    private static ClientLevel world;
    private static long clock;
    private static long nextSequence;
    private static long sequence;
    private static long terminalSequence;
    private static long lateCancelSequence;
    private static long lastStatus;
    private static int heartbeat;
    private static int slot;
    private static ResourceLocation dimension;
    private static ItemStack original = ItemStack.EMPTY;
    private static boolean latched;
    private static boolean candidate;
    private static boolean tried;
    private static boolean live;
    private static boolean releasing;

    private PhalanxClientActions() { }

    public static void init() {
        PhalanxNetwork.setClientReceiver(PhalanxClientActions::receive);
        MountedSpearClientActions.init();
    }

    private static boolean usable(Minecraft mc) {
        return mc.player != null && mc.level != null && mc.getConnection() != null
                && mc.screen == null && mc.isWindowActive() && !mc.isPaused()
                && mc.player.isAlive() && !mc.player.isSpectator() && !mc.player.isSleeping()
                && !mc.player.isPassenger() && !mc.player.isFallFlying() && !mc.player.isUsingItem()
                && !ShieldSpearClientActions.groundPriority(mc.player)
                && mc.player.containerMenu == mc.player.inventoryMenu
                && mc.player.getMainHandItem().getItem() instanceof SpearItem
                && !com.sheralle.knightsedge.util.GeAttackRuntime.isGeItem(mc.player.getMainHandItem());
    }

    private static boolean sameSpearStack(ItemStack a, ItemStack b) {
        if (a.getItem() != b.getItem() || a.getCount() != b.getCount()) return false;
        net.minecraft.nbt.CompoundTag ta = a.getTag();
        net.minecraft.nbt.CompoundTag tb = b.getTag();
        if (ta == null && tb == null) return true;
        if (ta == null || tb == null) return false;
        net.minecraft.nbt.CompoundTag ca = ta.copy();
        net.minecraft.nbt.CompoundTag cb = tb.copy();
        // Ignore live combat sync mutations (poison consumption / durability wear) so Phalanx doesn't snap off mid-hit!
        ca.remove("PoisonAmount"); cb.remove("PoisonAmount");
        ca.remove("Damage"); cb.remove("Damage");
        return ca.equals(cb);
    }

    private static final java.util.Map<UUID, Boolean> WALK_STATE = new java.util.HashMap<>();

    static boolean walkMoving(LivingEntity entity, float partial) {
        if (entity == null) return false;
        float speed = entity.walkAnimation.speed(partial);
        boolean prev = WALK_STATE.getOrDefault(entity.getUUID(), false);
        boolean next = prev ? speed > 0.010F : speed > 0.025F;
        WALK_STATE.put(entity.getUUID(), next);
        return next;
    }

    private static boolean sameContext(Minecraft mc) {
        return usable(mc) && mc.player.getInventory().selected == slot
                && mc.level.dimension().location().equals(dimension)
                && sameSpearStack(original, mc.player.getMainHandItem());
    }

    /** Called AFTER stance cancellation, before vanilla dispatches item/entity use. */
    public static void onInteraction(InputEvent.InteractionKeyMappingTriggered event) {
        if (!event.isUseItem()) return;
        Minecraft mc = Minecraft.getInstance();
        checkWorld(mc);
        if (mc.player != null && ShieldSpearClientActions.groundPriority(mc.player)) {
            stop(PhalanxNetwork.Action.CANCEL);
            candidate = false;
            return;
        }
        if (mc.player != null && mc.player.isFallFlying()
                && mc.player.getMainHandItem().getItem() instanceof SpearItem) {
            stop(PhalanxNetwork.Action.CANCEL);
            // Common use restrictions reject the spear hand, preserving shield fallback.
            return;
        }
        if (!latched) {
            latched = true;
            candidate = !live && !releasing && usable(mc) && mc.options.keyUse.isDown()
                    && (mc.hitResult == null || mc.hitResult.getType() != HitResult.Type.BLOCK);
            tried = false;
        }
        // Mounted gestures and block-first gestures remain vanilla for their entire press.
        if (candidate && mc.player != null && !mc.player.isPassenger()) {
            event.setSwingHand(false);
            if (tried) event.setCanceled(true);
        }
    }

    /** Only these vanilla paths may produce START; raw RMB and block callbacks never do. */
    public static void onUsePath(PlayerInteractEvent event) {
        // Entity callbacks must reach the real entity first; PASS falls through to RightClickItem.
        if (!(event instanceof PlayerInteractEvent.RightClickItem)
                || !event.getLevel().isClientSide() || event.getHand() != InteractionHand.MAIN_HAND
                || event.isCanceled() || !latched || !candidate) return;
        Minecraft mc = Minecraft.getInstance();
        if (event.getEntity() != mc.player || !usable(mc)) return;
        event.setCancellationResult(InteractionResult.CONSUME);
        event.setCanceled(true);
        if (tried) return;
        tried = true;
        live = true;
        releasing = false;
        sequence = ++nextSequence;
        slot = mc.player.getInventory().selected;
        dimension = mc.level.dimension().location();
        original = mc.player.getMainHandItem().copy();
        heartbeat = 0;
        lastStatus = clock;
        send(PhalanxNetwork.Action.START);
    }

    private static void send(PhalanxNetwork.Action action) {
        PhalanxNetwork.send(new PhalanxNetwork.Input(action, sequence, slot, dimension));
    }

    private static void stop(PhalanxNetwork.Action action) {
        Minecraft mc = Minecraft.getInstance();
        if (action == PhalanxNetwork.Action.RELEASE && releasing) return;
        if (live || releasing) {
            if (mc.getConnection() != null) send(action);
            if (action == PhalanxNetwork.Action.RELEASE) {
                live = false;
                releasing = true;
                return;
            }
            terminalSequence = Math.max(terminalSequence, sequence);
            if (mc.player != null) {
                ENDED.merge(mc.player.getUUID(), sequence, Math::max);
                Visual visual = VISUALS.get(mc.player.getUUID());
                if (visual != null && visual.sequence == sequence) {
                    if (renderable(mc.player) && visual.sameWeapon(mc.player) && !visual.ending) {
                        endVisual(mc.player.getUUID(), sequence);
                    } else {
                        VISUALS.remove(mc.player.getUUID());
                    }
                }
            }
        }
        live = false;
        releasing = false;
        original = ItemStack.EMPTY;
        // Keep tried/latched until physical release: rejection/timeout cannot auto-restart.
    }

    private static void releaseKey() {
        stop(PhalanxNetwork.Action.RELEASE);
        latched = false;
        candidate = false;
        tried = false;
    }

    public static void onMouse(InputEvent.MouseButton.Post event) {
        if (event.getAction() == GLFW.GLFW_RELEASE
                && Minecraft.getInstance().options.keyUse.matchesMouse(event.getButton())) releaseKey();
    }

    public static void onKey(InputEvent.Key event) {
        if (event.getAction() == GLFW.GLFW_RELEASE
                && Minecraft.getInstance().options.keyUse.matches(event.getKey(), event.getScanCode())) releaseKey();
    }

    public static boolean blocksAttackInput() {
        return (live || releasing) && Minecraft.getInstance().player != null
                && !Minecraft.getInstance().player.isPassenger();
    }

    /** True while the local player is actively holding ground Phalanx RMB (for RLMB -> Phantom Flurry). */
    static boolean holdingForFlurry() {
        Minecraft mc = Minecraft.getInstance();
        return live && !releasing && mc.player != null && !mc.player.isPassenger() && !mc.player.isFallFlying()
                && mc.player.getMainHandItem().getItem() instanceof SpearItem
                && !com.sheralle.knightsedge.util.GeAttackRuntime.isGeItem(mc.player.getMainHandItem());
    }

    /** Smoothly hands an active Phalanx hold off to Phantom Flurry while latching RMB until released. */
    static void handoffToFlurry() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            SpearErgonomics.notifyPhalanxHandoff(mc.player.getUUID());
        }
        if (live || releasing) {
            if (mc.getConnection() != null) send(PhalanxNetwork.Action.CANCEL);
            terminalSequence = Math.max(terminalSequence, sequence);
            if (mc.player != null) {
                ENDED.merge(mc.player.getUUID(), sequence, Math::max);
                VISUALS.remove(mc.player.getUUID());
                AUTHORITY.remove(mc.player.getUUID());
                PROGRESS.remove(mc.player.getUUID());
            }
        }
        live = false;
        releasing = false;
        original = ItemStack.EMPTY;
        // Keep latched/tried true so still-held RMB does not immediately re-enter Phalanx after Flurry.
        latched = mc.options.keyUse.isDown();
        candidate = false;
        tried = latched;
    }

    public static void discardLocalRecovery() {
        Minecraft mc = Minecraft.getInstance();
        if (!live && !releasing && mc.player != null) {
            Visual visual = VISUALS.get(mc.player.getUUID());
            if (visual != null && renderable(mc.player) && visual.sameWeapon(mc.player) && !visual.ending) {
                endVisual(mc.player.getUUID(), visual.sequence);
            } else {
                VISUALS.remove(mc.player.getUUID());
            }
        }
    }

    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.isPaused()) return;
        clock++;
        checkWorld(mc);
        if ((live || releasing) && (!sameContext(mc) || clock - lastStatus > 40)) {
            stop(PhalanxNetwork.Action.CANCEL);
        }
        if (!mc.options.keyUse.isDown()) {
            releaseKey();
        } else if (live && ++heartbeat >= PhalanxNetwork.HEARTBEAT_INTERVAL_TICKS) {
            heartbeat = 0;
            send(PhalanxNetwork.Action.KEEP_ALIVE);
        }
        if (mc.player != null && !mc.player.isPassenger() && !mc.player.isFallFlying() && !mc.player.isSleeping()
                && mc.player.getMainHandItem().getItem() instanceof SpearItem
                && !com.sheralle.knightsedge.util.GeAttackRuntime.isGeItem(mc.player.getMainHandItem())) {
            boolean combatActive = live || releasing
                    || SpearThrustClientActions.active(mc.player)
                    || PhantomFlurryClientActions.active(mc.player)
                    || ShieldSpearClientActions.usingShield(mc.player)
                    || StanceAuthorityClientActions.active(mc.player);
            boolean standing = mc.player.walkAnimation.speed(0.0F) < 0.05F;
            if (standing || combatActive) {
                float diff = Mth.wrapDegrees(mc.player.yHeadRot - mc.player.yBodyRot);
                float maxStep = combatActive ? 28.0F : 22.0F;
                float step = Math.abs(diff) <= maxStep ? diff : Math.copySign(maxStep, diff);
                mc.player.yBodyRot = Mth.wrapDegrees(mc.player.yBodyRot + step);
                mc.player.yBodyRotO = Mth.wrapDegrees(mc.player.yBodyRotO + step);
            }
        }
        VISUALS.entrySet().removeIf(entry -> {
            Player player = mc.level == null ? null : mc.level.getPlayerByUUID(entry.getKey());
            Visual visual = entry.getValue();
            rememberProgress(entry.getKey(), visual.sequence, age(visual, 0));
            return !renderable(player) || visual.ending && !visual.sameWeapon(player)
                    || (visual.ending ? clock - visual.endedAt >= visual.retractTicks
                    : clock - visual.received > 12);
        });
    }

    private static void checkWorld(Minecraft mc) {
        if (world != mc.level) {
            stop(PhalanxNetwork.Action.CANCEL);
            VISUALS.clear();
            ENDED.clear();
            ACTORS.clear();
            PROGRESS.clear();
            AUTHORITY.clear();
            WALK_STATE.clear();
            SpearAfterimageRenderer.clear();
            WeaponBladeTrailRenderer.clear();
            world = mc.level;
        }
    }

    public static void clear() {
        stop(PhalanxNetwork.Action.CANCEL);
        VISUALS.clear();
        ENDED.clear();
        ACTORS.clear();
        PROGRESS.clear();
        AUTHORITY.clear();
        WALK_STATE.clear();
        SpearAfterimageRenderer.clear();
        WeaponBladeTrailRenderer.clear();
        world = null;
        latched = candidate = tried = live = releasing = false;
    }

    private static void receive(PhalanxNetwork.Status status) {
        Minecraft mc = Minecraft.getInstance();
        checkWorld(mc);
        if (status.revision() > 0) {
            receiveAuthority(status, mc);
            return;
        }
        if (mc.level == null || mc.player == null
                || !mc.level.dimension().location().equals(status.dimension())) return;
        Player actor = mc.level.getPlayerByUUID(status.playerId());
        Integer previousActor = ACTORS.get(status.playerId());
        if (actor != null && actor.getId() != status.entityId()) return;
        if (previousActor != null && previousActor != status.entityId()) {
            if (actor == null) return;
            // A new entity incarnation (respawn/reconnect) owns a fresh remote ledger.
            VISUALS.remove(status.playerId());
            ENDED.remove(status.playerId());
            PROGRESS.remove(status.playerId());
        }
        ACTORS.put(status.playerId(), status.entityId());
        boolean local = status.playerId().equals(mc.player.getUUID());
        boolean terminal = status.phase() == PhalanxNetwork.Phase.END || status.phase() == PhalanxNetwork.Phase.REJECT;
        if (local) {
            if (status.sequence() <= terminalSequence) {
                if (!terminal && lateCancelSequence != status.sequence() && mc.getConnection() != null) {
                    lateCancelSequence = status.sequence();
                    PhalanxNetwork.send(new PhalanxNetwork.Input(PhalanxNetwork.Action.CANCEL,
                            status.sequence(), slot, status.dimension()));
                }
                return;
            }
            if (!live && !releasing || status.sequence() != sequence) return;
            if (!sameContext(mc) || !mc.options.keyUse.isDown()) {
                stop(PhalanxNetwork.Action.CANCEL);
                return;
            }
            lastStatus = clock;
            if (terminal) {
                live = releasing = false;
                terminalSequence = Math.max(terminalSequence, status.sequence());
                original = ItemStack.EMPTY;
            }
        }
        if (terminal) {
            endVisual(status.playerId(), status.sequence());
            return;
        }
        if (status.sequence() <= ENDED.getOrDefault(status.playerId(), 0L)) return;
        Progress progress = PROGRESS.get(status.playerId());
        if (progress != null && progress.sequence > status.sequence()) return;
        Player player = mc.level.getPlayerByUUID(status.playerId());
        if (player == null || player.getId() != status.entityId() || !renderable(player)) return;
        Visual old = VISUALS.get(status.playerId());
        if (old != null && old.sequence > status.sequence()) return;
        Visual visual = old != null && old.sequence == status.sequence() ? old : new Visual(status.sequence(), player);
        // Elapsed is monotone; duplicate START/HOLD cannot restart the thrust timeline.
        visual.elapsed = Math.max(age(visual, 0), Math.max(0, status.elapsedTicks()));
        if (progress != null && progress.sequence == status.sequence()) {
            visual.elapsed = Math.max(visual.elapsed, progress.elapsed);
        }
        rememberProgress(status.playerId(), status.sequence(), visual.elapsed);
        visual.received = clock;
        VISUALS.put(status.playerId(), visual);
        StanceClientActions.discardVisual(status.playerId());
    }

    private static void receiveAuthority(PhalanxNetwork.Status status, Minecraft mc) {
        if (mc.level == null || mc.player == null || !mc.level.dimension().location().equals(status.dimension())) return;
        Player player = mc.level.getPlayerByUUID(status.playerId());
        if (player == null || player.getId() != status.entityId()) return;
        PhalanxNetwork.Status previous = AUTHORITY.get(status.playerId());
        if (previous != null && previous.entityId() != status.entityId()) {
            AUTHORITY.remove(status.playerId()); ENDED.remove(status.playerId()); VISUALS.remove(status.playerId());
            previous = null;
        }
        if (status.sequence() <= ENDED.getOrDefault(status.playerId(), 0L)
                || previous != null && (status.sequence() < previous.sequence()
                || status.sequence() == previous.sequence() && (status.revision() <= previous.revision()
                || status.serverTick() < previous.serverTick()))
                || status.phaseStartTick() > status.serverTick() || status.actionStartTick() > status.serverTick()) return;
        boolean local = player == mc.player;
        boolean terminal = status.phase() == PhalanxNetwork.Phase.END || status.phase() == PhalanxNetwork.Phase.CANCEL
                || status.phase() == PhalanxNetwork.Phase.REJECT;
        if (local && status.sequence() != sequence) return;
        if (!terminal && (!renderable(player) || local && (!sameContext(mc) || !live && !releasing))) return;
        AUTHORITY.put(status.playerId(), status);
        if (local) lastStatus = clock;
        if (terminal) {
            ENDED.merge(status.playerId(), status.sequence(), Math::max);
            Visual ended = VISUALS.get(status.playerId());
            if (ended != null && ended.sequence == status.sequence()) {
                if (renderable(player) && ended.sameWeapon(player) && !ended.ending) {
                    endVisual(status.playerId(), status.sequence());
                } else {
                    VISUALS.remove(status.playerId());
                }
            }
            if (local) {
                live = releasing = false;
                terminalSequence = Math.max(terminalSequence, status.sequence());
                original = ItemStack.EMPTY;
            }
            return;
        }
        Visual visual = VISUALS.get(status.playerId());
        if (visual == null || visual.sequence != status.sequence()) {
            visual = new Visual(status.sequence(), player);
            visual.elapsed = Math.max(0, status.elapsedTicks());
        }
        if (status.phase() == PhalanxNetwork.Phase.RECOVER) {
            if (status.actionEndTick() <= status.phaseStartTick()) return;
            long endedAt = clock - Math.max(0, status.serverTick() - status.phaseStartTick());
            if (!visual.ending) {
                visual.tailStack = player.getMainHandItem();
                visual.retractPrefix = SpearOrdinaryClientActions.crouching(player) ? "crouch_" : "";
                visual.retractFrom = supplied(player, visual, mc.getFrameTime());
                visual.ending = true;
                visual.endedAt = endedAt;
            } else visual.endedAt = Math.min(visual.endedAt, endedAt);
            visual.authorityRecovery = true;
            visual.retractTicks = PhalanxNetwork.RETRACT_TICKS;
            if (local) { live = false; releasing = true; }
        } else {
            if (visual.ending) return; // A same-sequence late START/HOLD cannot revive recovery.
            visual.elapsed = Math.max(age(visual, 0), Math.max(0, status.elapsedTicks()));
        }
        visual.received = clock;
        VISUALS.put(status.playerId(), visual);
        StanceClientActions.discardVisual(status.playerId());
    }

    private static void endVisual(UUID player, long seq) {
        ENDED.merge(player, seq, Math::max);
        Visual visual = VISUALS.get(player);
        if (visual != null && visual.sequence == seq && !visual.ending) {
            Minecraft mc = Minecraft.getInstance();
            Player actor = mc.level == null ? null : mc.level.getPlayerByUUID(player);
            if (actor == null || !visual.sameWeapon(actor)) {
                VISUALS.remove(player);
                return;
            }
            // Rebase at END: earlier legitimate inventory synchronization may replace the object.
            visual.tailStack = actor.getMainHandItem();
            visual.retractPrefix = SpearOrdinaryClientActions.crouching(actor) ? "crouch_" : "";
            if (SpearOrdinaryAnimation.available()) {
                visual.retractFrom = supplied(actor, visual, mc.getFrameTime());
            }
            visual.elapsed = age(visual, 0);
            visual.ending = true;
            visual.endedAt = clock;
        }
    }

    private static void rememberProgress(UUID player, long seq, float elapsed) {
        Progress old = PROGRESS.get(player);
        if (old == null || old.sequence < seq) {
            PROGRESS.put(player, new Progress(seq, Math.min(PhalanxNetwork.TOTAL_STARTUP_TICKS, elapsed)));
        } else if (old.sequence == seq && elapsed > old.elapsed) {
            PROGRESS.put(player, new Progress(seq, Math.min(PhalanxNetwork.TOTAL_STARTUP_TICKS, elapsed)));
        }
    }

    private static boolean renderable(Player player) {
        return renderable(player, false);
    }

    private static boolean idleRenderable(Player player) {
        return renderable(player, true);
    }

    private static boolean renderable(Player player, boolean allowShieldGuard) {
        Minecraft mc = Minecraft.getInstance();
        boolean using = player.isUsingItem();
        boolean allowedUse = !using || (allowShieldGuard && ShieldSpearClientActions.usingShield(player));
        return player != null && mc.player != null && player.isAlive() && !player.isSpectator()
                && !player.isPassenger() && !player.isSleeping() && allowedUse
                && player.getMainHandItem().getItem() instanceof SpearItem
                && !com.sheralle.knightsedge.util.GeAttackRuntime.isGeItem(player.getMainHandItem())
                && player.distanceToSqr(mc.player) <= PhalanxNetwork.VISUAL_RADIUS * PhalanxNetwork.VISUAL_RADIUS;
    }

    private static Visual visual(LivingEntity entity) {
        if (!(entity instanceof Player player) || !renderable(player) || player.isFallFlying()) return null;
        Visual visual = VISUALS.get(player.getUUID());
        if (visual != null && visual.ending && visual.authorityRecovery
                && clock - visual.endedAt + Minecraft.getInstance().getFrameTime() >= visual.retractTicks)
            return null; // The last four authority ticks belong to the existing actual-rest handoff.
        if (visual != null && visual.ending && !visual.sameWeapon(player)) {
            // Render entry points must stop hiding offhand before the next client tick as well.
            VISUALS.remove(player.getUUID());
            return null;
        }
        return visual;
    }

    public static boolean showing(LivingEntity entity) {
        return visual(entity) != null;
    }

    private static float age(Visual visual, float partial) {
        return Math.min(PhalanxNetwork.TOTAL_STARTUP_TICKS, visual.elapsed
                + (visual.ending ? 0 : Math.min(4, clock - visual.received + partial)));
    }

    private static float smooth(float value) {
        float t = Mth.clamp(value, 0, 1);
        return t * t * (3 - 2 * t);
    }

    private static Motion motion(Visual visual, float partial) {
        float age = age(visual, partial);
        float fade = visual.ending ? Math.max(0, 1 - (clock - visual.endedAt + partial) / 3.0F) : 1;
        return new Motion(smooth(age / PhalanxNetwork.RAISE_TICKS) * fade,
                smooth((age - PhalanxNetwork.RAISE_TICKS) / PhalanxNetwork.GRIP_TICKS) * fade,
                smooth((age - PhalanxNetwork.RAISE_TICKS - PhalanxNetwork.GRIP_TICKS)
                        / PhalanxNetwork.THRUST_TICKS) * fade);
    }

    public static HumanoidModel.ArmPose armPose(LivingEntity entity, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) return null;
        if (showing(entity)) return POSE;
        if (entity instanceof AbstractClientPlayer player
                && Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player) instanceof PlayerRenderer renderer
                && renderer.getModel() instanceof SuppliedSpearPlayerModel) {
            // Let vanilla choose ITEM/normal arm poses before the final ordinary delta pass.
            return null;
        }
        if (SpearOrdinaryClientActions.active(entity)) return POSE;
        return idleEligible(entity) ? IDLE_POSE : null;
    }

    private static boolean geHeldIdle(LivingEntity entity) {
        if (!(entity instanceof Player player)) return false;
        return player.isAlive() && !player.isSpectator() && !player.isPassenger()
                && !player.isSleeping() && !player.isUsingItem()
                && !player.isFallFlying() && !player.isSwimming()
                && com.sheralle.knightsedge.util.GeAttackRuntime.isGeItem(player.getMainHandItem())
                && !StanceClientActions.hasVisual(player)
                && SpearOrdinaryAnimation.available();
    }

    private static boolean geIdleCarry(LivingEntity entity) {
        return geHeldIdle(entity) && !GeAttackFlexClientActions.owns(entity);
    }

    static boolean applyGeIdleExitBody(PlayerModel<?> model, LivingEntity entity, boolean slim) {
        if (!geHeldIdle(entity)) return false;
        applyIdleBaselineBody(model, entity, slim, true);
        return true;
    }

    static void applyIdleBaselineBody(PlayerModel<?> model, LivingEntity entity, boolean slim, boolean ge) {
        float partial = Minecraft.getInstance().getFrameTime();
        float walkTime = (entity.tickCount + partial) / 20.0F;
        boolean walking = walkMoving(entity, partial);
        boolean crouch = SpearOrdinaryClientActions.crouching(entity);
        String name = crouch
                ? (walking ? "crouch_walk" : "crouch_idle")
                : walking ? (entity.isSprinting() ? "sprint" : "walk") : "idle";
        SpearAnimationSamples.Sample sample = GroundSpearAim.apply(
                SpearOrdinaryAnimation.sample(name, walkTime), aimRotation(entity, null, partial));
        if (!walking) sample = SpearErgonomics.refineIdleSample(sample, walkTime, crouch, ge);
        sample = SpearErgonomics.refineThirdPersonBody(sample, entity, false, partial, !walking);
        sample = SpearErgonomics.repinSampleToBody(sample);
        sample = SpearErgonomics.applyOneThirdShaftGrip(sample, ge, crouch, false);
        boolean left = entity.getMainArm() == HumanoidArm.LEFT;
        setPart(model.body, sample.body(), left);
        Vector3f headPosition = sample.head().position();
        model.head.setPos(left ? -headPosition.x : headPosition.x, headPosition.y, headPosition.z);
        // Keep eyes locked on player crosshair/target (zero torso-torque sideways head drift).
        model.hat.copyFrom(model.head);
        setPart(left ? model.leftLeg : model.rightLeg, sample.rightLeg(), left);
        setPart(left ? model.rightLeg : model.leftLeg, sample.leftLeg(), left);
        setSuppliedArm(left ? model.leftArm : model.rightArm, sample, true, left, slim);
        if (!ShieldSpearClientActions.keepVisible(entity)) {
            SpearAnimationSamples.Sample flightOffhand = FlightSpearOffhand.reference(entity, partial);
            setSuppliedArm(left ? model.rightArm : model.leftArm,
                    flightOffhand == null ? sample : flightOffhand, false, left, slim);
        }
    }

    private static boolean idleEligible(LivingEntity entity) {
        if (geIdleCarry(entity)) return true;
        return entity instanceof Player player && idleRenderable(player) && !player.swinging
                && player.getAttackAnim(0) == 0 && (!StanceClientActions.hasVisual(player)
                || StanceAuthorityClientActions.returningToRest(player)
                || StanceFlexClientActions.canceling(player))
                && SpearOrdinaryAnimation.available();
    }

    public static boolean animating(LivingEntity entity) {
        if (ShieldSpearClientActions.frame(entity, Minecraft.getInstance().getFrameTime()) != null) return true;
        return showing(entity) ? SpearOrdinaryAnimation.available()
                : SpearOrdinaryClientActions.active(entity) || idleEligible(entity);
    }

    static String renderOwner(LivingEntity entity, float partial) {
        String action = actionOwner(entity, partial);
        // Active self-contained skill overlays own their full stance; releasing Shift mid-PhantomFlurry must not flicker!
        if (action.startsWith("riding-surge:") || action.startsWith("phantom-flurry:")) {
            return action;
        }
        // Keeping spear.idle steady while offhand raises/lowers the shield must not trigger a fake transition.
        boolean pureGuard = "rest:true".equals(action) && ShieldSpearClientActions.usingShield(entity);
        String useTag = pureGuard ? "guard" : String.valueOf(entity.isUsingItem());
        return action + ":context:" + entity.isPassenger() + ":" + entity.isFallFlying()
                + ":" + SpearOrdinaryClientActions.crouching(entity) + ":" + useTag
                + ":" + walkMoving(entity, partial) + ":" + entity.isSprinting();
    }

    private static String actionOwner(LivingEntity entity, float partial) {
        String shield = ShieldSpearClientActions.renderOwner(entity, partial);
        if (shield != null) return shield;
        Visual state = visual(entity);
        if (state != null) return "phalanx:" + state.sequence + ":" + state.ending;
        String mounted = MountedSpearClientActions.renderOwner(entity);
        if (mounted != null) return mounted;
        String ordinary = SpearOrdinaryClientActions.renderOwner(entity);
        if (ordinary != null) return ordinary;
        return "rest:" + animating(entity);
    }

    private static SpearAnimationSamples.Sample supplied(LivingEntity entity, Visual visual, float partial) {
        ShieldSpearAnimation.Frame shield = ShieldSpearClientActions.frame(entity, partial);
        if (shield != null) return shield.pose();
        float walkTime = (entity.tickCount + partial) / 20.0F;
        if (geIdleCarry(entity)) {
            boolean walking = walkMoving(entity, partial);
            boolean crouch = SpearOrdinaryClientActions.crouching(entity);
            String name = crouch ? (walking ? "crouch_walk" : "crouch_idle")
                    : walking ? (entity.isSprinting() ? "sprint" : "walk") : "idle";
            SpearAnimationSamples.Sample base = SpearOrdinaryAnimation.sample(name, walkTime);
            return !walking ? SpearErgonomics.refineIdleSample(base, walkTime, crouch, true) : base;
        }
        if (visual == null) {
            return SpearOrdinaryClientActions.pose(entity, partial);
        }
        float progress = age(visual, partial) / PhalanxNetwork.TOTAL_STARTUP_TICKS;
        String prefix = SpearOrdinaryClientActions.crouching(entity) ? "crouch_" : "";
        if (visual.ending) prefix = visual.retractPrefix;
        String start = prefix + "thrust";
        SpearAnimationSamples.Sample current = SpearOrdinaryAnimation.sample(start,
                progress * SpearOrdinaryAnimation.length(start));
        if (visual.ending) {
            float end = Mth.clamp((clock - visual.endedAt + partial) / visual.retractTicks, 0, 1);
            // Incomplete startups retract from their actual pose, not the full-extension endpoint.
            SpearAnimationSamples.Sample from = visual.retractFrom == null ? current : visual.retractFrom;
            String retract = prefix + "retract";
            return from.blend(SpearOrdinaryAnimation.sample(retract,
                    end * SpearOrdinaryAnimation.length(retract)), smooth(end / 0.2F));
        }
        if (progress >= 1) {
            // Repeated/clamped HOLD statuses must not restart this cosmetic blend-in.
            if (visual.holdStarted == Long.MIN_VALUE) visual.holdStarted = clock;
            float holdAge = clock - visual.holdStarted + partial;
            float weight = smooth(entity.walkAnimation.speed(partial)) * smooth(holdAge / 4.0F);
            String gait = prefix.isEmpty() && entity.isSprinting() ? "sprint_two_hand" : prefix + "walk_two_hand";
            SpearAnimationSamples.Sample baseHold = SpearOrdinaryAnimation.sample(prefix + "hold", holdAge / 20);
            SpearAnimationSamples.Sample gaitSample = SpearOrdinaryAnimation.sample(gait, walkTime);
            return baseHold.blend(gaitSample, weight);
        }
        return current;
    }

    private static Quaternionf mirrored(Quaternionf value, boolean leftHanded) {
        return leftHanded ? new Quaternionf(value.x, -value.y, -value.z, value.w) : new Quaternionf(value);
    }

    static void setArm(ModelPart part, Quaternionf rotation) {
        // Bundled JOML 1.10.5 getEulerAnglesZYX has +y*y in the roll denominator.
        // Invert ModelPart's Rz * Ry * Rx explicitly, including normalization and the pole case.
        double x = rotation.x, y = rotation.y, z = rotation.z, w = rotation.w;
        double norm = x * x + y * y + z * z + w * w;
        double sinPitch = Math.max(-1.0D, Math.min(1.0D, 2.0D * (w * y - z * x) / norm));
        if (Math.abs(sinPitch) >= 1.0D - 1.0E-10D) {
            part.xRot = 0;
            part.yRot = (float) Math.copySign(Math.PI / 2.0D, sinPitch);
            part.zRot = (float) Math.atan2(2.0D * (w * z - x * y), norm - 2.0D * (x * x + z * z));
        } else {
            part.xRot = (float) Math.atan2(2.0D * (w * x + y * z), norm - 2.0D * (x * x + y * y));
            part.yRot = (float) Math.asin(sinPitch);
            part.zRot = (float) Math.atan2(2.0D * (w * z + x * y), norm - 2.0D * (y * y + z * z));
        }
    }

    private static void setSuppliedArm(ModelPart part, SpearAnimationSamples.Sample sample, boolean main, boolean left) {
        setSuppliedArm(part, sample, main, left, false);
    }

    private static void setSuppliedArm(ModelPart part, SpearAnimationSamples.Sample sample, boolean main,
                                       boolean left, boolean slim) {
        setArm(part, mirrored(sample.arm(main), left));
        // Keep slim (Alex) arm pivot directly at torso socket (±5.0 px): its 3px box spans x=[-2,1]
        // placing the inner face flush at ±4.0 px with 0.000 px shoulder gap (adding ±0.5 opened a sky slit!).
        Vector3f pivot = new Vector3f(main ? sample.rightPivot() : sample.leftPivot());
        part.setPos(left ? -pivot.x : pivot.x, pivot.y, pivot.z);
    }

    private static void setPart(ModelPart part, SpearAnimationSamples.Part sample, boolean left) {
        setArm(part, mirrored(sample.rotation(), left));
        Vector3f position = sample.position();
        part.setPos(left ? -position.x : position.x, position.y, position.z);
    }

    static SpearAnimationSamples.Sample aimedShieldSample(LivingEntity entity, float partial) {
        ShieldSpearAnimation.Frame frame = ShieldSpearClientActions.frame(entity, partial);
        if (frame == null) return null;
        return GroundSpearAim.apply(frame.pose(), aimRotation(entity, null, partial));
    }

    static SpearAnimationSamples.Sample refinedThirdPersonSample(LivingEntity entity, float partial) {
        if (!animating(entity) || !SpearOrdinaryAnimation.available()) return null;
        if (ShieldSpearClientActions.keepVisible(entity) || entity.isPassenger() || entity.isFallFlying() || entity.isSwimming()) return null;
        if (GeAttackFlexClientActions.owns(entity) || GeIdlePose.active(entity) || StanceClientActions.hasVisual(entity)) return null;
        SpearAnimationSamples.Sample sample = aimedSample(entity, visual(entity), partial);
        boolean ge = com.sheralle.knightsedge.util.GeAttackRuntime.isGeItem(entity.getMainHandItem());
        if (ge) sample = SpearErgonomics.refineThirdPersonBody(sample, entity, visual(entity) != null, partial, false);
        return SpearErgonomics.repinSampleToBody(sample);
    }

    private static boolean isRigidOneThirdCarry(LivingEntity entity, Visual v, float partial) {
        return v == null
                && !SpearOrdinaryClientActions.active(entity)
                && !entity.isPassenger()
                && !entity.isFallFlying()
                && ShieldSpearClientActions.frame(entity, partial) == null;
    }

    /** Continuous 0..1 weight for unified Flex Phalanx (eliminates rigid-to-flex snap on RLMB!). */
    static float phalanxFlexWeight(LivingEntity entity, float partial) {
        Visual v = visual(entity);
        if (v == null || entity.isPassenger() || entity.isFallFlying() || entity.isSwimming()) return -1.0F;
        if (ShieldSpearClientActions.keepVisible(entity) || ShieldSpearClientActions.shield(entity.getOffhandItem())) return -1.0F;
        if (v.ending) {
            float end = Mth.clamp((clock - v.endedAt + partial) / Math.max(6.0F, v.retractTicks), 0.0F, 1.0F);
            return 1.0F - smooth(end);
        }
        float rise = Mth.clamp(age(v, partial) / Math.max(7.0F, PhalanxNetwork.TOTAL_STARTUP_TICKS), 0.0F, 1.0F);
        return smooth(rise);
    }

    public static void applySuppliedBody(PlayerModel<?> model, LivingEntity entity, boolean slim) {
        float partial = Minecraft.getInstance().getFrameTime();
        Visual v = visual(entity);
        boolean ge = com.sheralle.knightsedge.util.GeAttackRuntime.isGeItem(entity.getMainHandItem());
        SpearAnimationSamples.Sample sample = aimedSample(entity, v, partial);
        if (ge) sample = SpearErgonomics.refineThirdPersonBody(sample, entity, v != null, partial, false);
        sample = SpearErgonomics.repinSampleToBody(sample);
        if (!entity.isPassenger() && !entity.isFallFlying() && !entity.isSwimming()) {
            sample = SpearErgonomics.zeroGroundBodyDrift(sample);
        }
        if (isRigidOneThirdCarry(entity, v, partial)) {
            sample = SpearErgonomics.applyOneThirdShaftGrip(sample, ge, SpearOrdinaryClientActions.crouching(entity), false);
        }
        boolean left = entity.getMainArm() == HumanoidArm.LEFT;
        setPart(model.body, sample.body(), left);
        // Keep vanilla look yaw/pitch; only move the neck with the animated body.
        Vector3f headPosition = sample.head().position();
        model.head.setPos(left ? -headPosition.x : headPosition.x, headPosition.y, headPosition.z);
        // Keep eyes locked on player crosshair/target (zero torso-torque sideways head drift).
        model.hat.copyFrom(model.head);
        setPart(left ? model.leftLeg : model.rightLeg, sample.rightLeg(), left);
        setPart(left ? model.rightLeg : model.leftLeg, sample.leftLeg(), left);
        setSuppliedArm(left ? model.leftArm : model.rightArm, sample, true, left, slim);
        if (!ShieldSpearClientActions.keepVisible(entity)
                || ShieldSpearClientActions.frame(entity, partial) != null) {
            SpearAnimationSamples.Sample flightOffhand = FlightSpearOffhand.reference(entity, partial);
            setSuppliedArm(left ? model.rightArm : model.leftArm,
                    flightOffhand == null ? sample : flightOffhand, false, left, slim);
        }
    }

    private static SpearAnimationSamples.Sample aimedSample(LivingEntity entity, Visual visual, float partial) {
        SpearAnimationSamples.Sample sample = supplied(entity, visual, partial);
        return GroundSpearAim.apply(sample, aimRotation(entity, visual, partial));
    }

    private static Quaternionf aimRotation(LivingEntity entity, Visual visual, float partial) {
        // PlayerRenderer owns elytra pitch. Applying it here again would rotate the flight root twice.
        if (entity.isFallFlying()) return new Quaternionf();
        float headYawDelta = Mth.wrapDegrees(Mth.rotLerp(partial, entity.yHeadRotO, entity.yHeadRot)
                - Mth.rotLerp(partial, entity.yBodyRotO, entity.yBodyRot));
        // Allow mounted riders to aim left/right (±52°) as well as straight down/up toward ground/air targets!
        float yaw = entity.isPassenger() ? Mth.clamp(headYawDelta, -52.0F, 52.0F) : headYawDelta;
        boolean stationaryIdle = !walkMoving(entity, partial) && idleEligible(entity)
                && !entity.isPassenger() && !entity.isFallFlying();
        float weight = visual != null || MountedSpearClientActions.active(entity)
                || ShieldSpearClientActions.usingShield(entity)
                || ShieldSpearClientActions.frame(entity, partial) != null
                || PhantomFlurryClientActions.active(entity) ? 1.0F
                : (stationaryIdle ? 0.25F : SpearOrdinaryClientActions.aimWeight(entity, partial));
        Quaternionf aim = GroundSpearAim.rotation(entity.getViewXRot(partial), yaw,
                weight);
        return mirrored(aim, entity.getMainArm() == HumanoidArm.LEFT);
    }

    public static void restoreModel(PlayerModel<?> model) {
        if (model instanceof SuppliedSpearPlayerModel suppliedModel) suppliedModel.restoreSuppliedPose();
        for (ModelPart part : new ModelPart[]{model.rightArm, model.leftArm, model.rightSleeve, model.leftSleeve}) {
            Snapshot originalPose = RESTORE.remove(part);
            if (originalPose != null) originalPose.restore(part);
        }
    }

    /** Independent scene-root weapon. Caller uses NONE, bypassing hand display transforms. */
    public static boolean transformThirdPerson(PoseStack pose, LivingEntity entity) {
        if (!animating(entity)) return false;
        float partial = Minecraft.getInstance().getFrameTime();
        Visual v = visual(entity);
        boolean ge = com.sheralle.knightsedge.util.GeAttackRuntime.isGeItem(entity.getMainHandItem());
        SpearAnimationSamples.Sample sample = aimedSample(entity, v, partial);
        // Apply identical body-socket repin + ground plant (and Ge refinement) as applySuppliedBody so weapon & hands NEVER desync!
        if (ge) sample = SpearErgonomics.refineThirdPersonBody(sample, entity, v != null, partial, false);
        sample = SpearErgonomics.repinSampleToBody(sample);
        if (!entity.isPassenger() && !entity.isFallFlying() && !entity.isSwimming()) {
            sample = SpearErgonomics.zeroGroundBodyDrift(sample);
        }
        if (isRigidOneThirdCarry(entity, v, partial)) {
            sample = SpearErgonomics.applyOneThirdShaftGrip(sample, ge, SpearOrdinaryClientActions.crouching(entity), false);
        }
        weaponPose(pose, sample, entity.getMainArm() == HumanoidArm.LEFT, ge);
        return true;
    }

    /** Matrix-only exit target for flexible stance; does not start or advance another action. */
    static org.joml.Matrix4f flexExitTransform(LivingEntity entity, boolean offhand, boolean firstPerson, float partial) {
        PoseStack pose = new PoseStack();
        if (offhand) return transformShield(pose, entity, partial, !firstPerson) ? new org.joml.Matrix4f(pose.last().pose()) : null;
        if (!SpearOrdinaryAnimation.available() || (!animating(entity) && !geHeldIdle(entity))) return null;
        SpearAnimationSamples.Sample sample;
        if (geHeldIdle(entity) || (!firstPerson && StanceFlexClientActions.isThrustFlex(entity, partial))) {
            float walkTime = (entity.tickCount + partial) / 20.0F;
            boolean walking = walkMoving(entity, partial);
            boolean crouch = SpearOrdinaryClientActions.crouching(entity);
            boolean geItem = com.sheralle.knightsedge.util.GeAttackRuntime.isGeItem(entity.getMainHandItem());
            boolean standing1P = firstPerson && !crouch && !entity.isPassenger() && !entity.isFallFlying()
                    && !entity.isSwimming() && ShieldSpearClientActions.frame(entity, partial) == null
                    && !ShieldSpearClientActions.usingShield(entity);
            String name = crouch
                    ? (walking ? "crouch_walk" : "crouch_idle")
                    : walking ? (entity.isSprinting() ? "sprint" : "walk") : "idle";
            SpearAnimationSamples.Sample raw = SpearOrdinaryAnimation.sample(name, walkTime);
            sample = firstPerson ? raw : GroundSpearAim.apply(raw, aimRotation(entity, null, partial));
            if (!walking && geItem && !standing1P) sample = SpearErgonomics.refineIdleSample(sample, walkTime, crouch, true);
            if (!firstPerson) sample = SpearErgonomics.repinSampleToBody(sample);
            if (!entity.isPassenger() && !entity.isFallFlying() && ShieldSpearClientActions.frame(entity, partial) == null) {
                sample = SpearErgonomics.applyOneThirdShaftGrip(sample, standing1P ? false : geItem, crouch, firstPerson);
            }
        } else {
            sample = firstPerson ? supplied(entity, visual(entity), partial)
                    : aimedSample(entity, visual(entity), partial);
        }
        if (sample == null) return null;
        boolean ge = com.sheralle.knightsedge.util.GeAttackRuntime.isGeItem(entity.getMainHandItem());
        weaponPose(pose, sample, entity.getMainArm() == HumanoidArm.LEFT, ge);
        return new org.joml.Matrix4f(pose.last().pose());
    }

    /** Authored shield world pivot, not an extra left-arm parent. Uses the equipped vanilla mesh. */
    public static boolean transformShield(PoseStack pose, LivingEntity entity, float partial) {
        boolean transformed = transformShield(pose, entity, partial, true);
        if (!transformed) ShieldEntryPose.observeVanillaOffhand(entity, partial);
        return transformed;
    }

    private static boolean transformShield(PoseStack pose, LivingEntity entity, float partial, boolean thirdPerson) {
        if (FlightSpearOffhand.transform(pose, entity, partial)) return true;
        ShieldSpearAnimation.Frame frame = ShieldSpearClientActions.frame(entity, partial);
        if (frame == null || !entity.getOffhandItem().is(net.minecraft.world.item.Items.SHIELD)) return false;
        if (entity.getMainArm() == HumanoidArm.LEFT) pose.scale(-1, 1, 1);
        SpearAnimationSamples.Part shield = frame.shield();
        if (thirdPerson) {
            Quaternionf aim = aimRotation(entity, visual(entity), partial);
            Vector3f center = new Vector3f(frame.pose().rightPivot()).add(frame.pose().leftPivot()).mul(0.5F);
            shield = new SpearAnimationSamples.Part(new Quaternionf(aim).mul(shield.rotation()),
                    aim.transform(new Vector3f(shield.position()).sub(center)).add(center));
        }
        pose.translate(shield.position().x / 16, shield.position().y / 16, shield.position().z / 16);
        pose.mulPose(shield.rotation());
        // Undo BEWLR's (1,-1,-1), and ItemRenderer's centering, once each.
        pose.scale(1, -1, -1);
        pose.translate(0.5D, 0.5D, 0.5D);
        // ShieldModel is centered at X=0 before ItemRenderer's -.5 offset and BEWLR flip.
        SpearPoseTransitions.restoreItemBasis(pose, entity.getMainArm() == HumanoidArm.LEFT, -0.5F);
        return true;
    }

    private static void weaponPose(PoseStack pose, SpearAnimationSamples.Sample sample, boolean left, boolean ge) {
        if (left) pose.scale(-1, 1, 1);
        // BB pivot (8,1,8) -> Java model (-8,23,8), in blocks. No arm/waist parent.
        pose.translate(-0.5D + sample.position().x, 23.0D / 16 + sample.position().y,
                0.5D + sample.position().z);
        pose.mulPose(sample.weapon());
        pose.translate(0.5D, -23.0D / 16, -0.5D);
        pose.translate(0, 1.5D, 0);
        pose.scale(-1, -1, 1);
        // ItemRenderer centers the unchanged mesh by (-.5,-.5,-.5).
        pose.translate(0.5D, 0.5D, 0.5D);
        // Pivot Ge strictly around its centered shaft axis (0.5, *, 0.5) so the yuan blade faces forward (-Z).
        if (ge) {
            pose.mulPose(Axis.YP.rotationDegrees(180.0F));
        }
        // Baked spear X=.5 becomes X=0 after ItemRenderer's centering.
        SpearPoseTransitions.restoreItemBasis(pose, left, 0);
    }

    private static void poseArms(HumanoidModel<?> model, LivingEntity entity, HumanoidArm arm) {
        if (model instanceof SuppliedSpearPlayerModel && animating(entity)) return;
        Visual visual = visual(entity);
        if (animating(entity)) {
            SpearAnimationSamples.Sample sample = aimedSample(entity, visual, Minecraft.getInstance().getFrameTime());
            boolean left = arm == HumanoidArm.LEFT;
            RESTORE.putIfAbsent(model.rightArm, Snapshot.capture(model.rightArm));
            RESTORE.putIfAbsent(model.leftArm, Snapshot.capture(model.leftArm));
            if (model instanceof PlayerModel<?> playerModel) {
                RESTORE.putIfAbsent(playerModel.rightSleeve, Snapshot.capture(playerModel.rightSleeve));
                RESTORE.putIfAbsent(playerModel.leftSleeve, Snapshot.capture(playerModel.leftSleeve));
            }
            setSuppliedArm(left ? model.leftArm : model.rightArm, sample, true, left);
            if (visual != null || SpearOrdinaryClientActions.active(entity)) {
                SpearAnimationSamples.Sample flightOffhand = FlightSpearOffhand.reference(entity,
                        Minecraft.getInstance().getFrameTime());
                setSuppliedArm(left ? model.rightArm : model.leftArm,
                        flightOffhand == null ? sample : flightOffhand, false, left);
            }
            return;
        }
        if (visual == null) return;
        Motion m = motion(visual, Minecraft.getInstance().getFrameTime());
        ModelPart main = arm == HumanoidArm.RIGHT ? model.rightArm : model.leftArm;
        ModelPart support = arm == HumanoidArm.RIGHT ? model.leftArm : model.rightArm;
        float sign = arm == HumanoidArm.RIGHT ? 1 : -1;
        main.xRot = Mth.lerp(m.raise, main.xRot, -1.25F + model.head.xRot * 0.35F - 0.3F * m.thrust);
        main.yRot = Mth.lerp(m.raise, main.yRot, model.head.yRot - sign * 0.18F);
        main.zRot = Mth.lerp(m.raise, main.zRot, sign * 0.08F);
        support.xRot = Mth.lerp(m.grip, support.xRot, -1.4F + model.head.xRot * 0.35F);
        support.yRot = Mth.lerp(m.grip, support.yRot, model.head.yRot + sign * 0.55F);
        support.zRot = Mth.lerp(m.grip, support.zRot, -sign * 0.12F);
    }

    public static boolean transform(PoseStack pose, LocalPlayer player, HumanoidArm arm, float partial, float equip) {
        Visual visual = visual(player);
        if (arm != player.getMainArm()) return false;
        // Supplied poses are drawn by RenderHandEvent with NONE display context.
        if (animating(player)) return false;
        if (visual == null) return false;
        Motion m = motion(visual, partial);
        float sign = arm == HumanoidArm.RIGHT ? 1 : -1;
        pose.translate(sign * (0.56D - 0.18D * m.grip), -0.52D - 0.6D * equip + 0.13D * m.raise,
                -0.72D + 0.2D * m.raise - 0.52D * m.thrust);
        pose.mulPose(Axis.XP.rotationDegrees(-18 * m.raise));
        pose.mulPose(Axis.YP.rotationDegrees(sign * 10 * m.grip));
        return true;
    }

    /** First-person items only; skin arms are intentionally omitted, including the fallback. */
    public static void renderHands(RenderHandEvent event) {
        ShieldEntryPose.firstPerson(event);
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player != null && event.getHand() == InteractionHand.OFF_HAND
                && player.getMainHandItem().getItem() instanceof SpearItem) {
            ItemStack offhand = player.getOffhandItem();
            if (!offhand.getItem().canPerformAction(offhand, ToolActions.SHIELD_BLOCK)) {
                event.setCanceled(true);
                return;
            }
        }
        Visual visual = player == null ? null : visual(player);
        if (player != null && animating(player)) {
            renderSuppliedHands(event, player, visual);
            return;
        }
        // Missing-resource fallback keeps vanilla held-item drawing, without injected skin arms.
        SpearPoseTransitions.firstPersonFallback(event);
    }

    private static boolean isStandingGroundCarry1P(LocalPlayer player, Visual visual, ShieldSpearAnimation.Frame shield) {
        return visual == null
                && shield == null
                && !SpearOrdinaryClientActions.active(player)
                && !SpearThrustClientActions.active(player)
                && !GeAttackFlexClientActions.owns(player)
                && !StanceClientActions.hasVisual(player)
                && !player.isPassenger()
                && !player.isFallFlying()
                && !player.isSwimming()
                && !SpearOrdinaryClientActions.crouching(player)
                && !ShieldSpearClientActions.usingShield(player);
    }

    private static void renderSuppliedHands(RenderHandEvent event, LocalPlayer player, Visual visual) {
        ShieldSpearAnimation.Frame shield = ShieldSpearClientActions.frame(player, event.getPartialTick());
        boolean twoHanded = !ShieldSpearClientActions.keepVisible(player)
                && (visual != null || SpearOrdinaryClientActions.active(player)) || shield != null;
        if (event.getHand() == InteractionHand.OFF_HAND) {
            boolean flightOffhand = FlightSpearOffhand.reference(player, event.getPartialTick()) != null;
            if ((shield != null || flightOffhand) && player.getOffhandItem().is(net.minecraft.world.item.Items.SHIELD)) {
                event.setCanceled(true);
                PoseStack pose = event.getPoseStack();
                org.joml.Matrix4f base = new org.joml.Matrix4f(pose.last().pose());
                org.joml.Matrix3f normal = new org.joml.Matrix3f(pose.last().normal());
                pose.pushPose();
                try {
                    if (flightOffhand) FlightSpearOffhand.firstPersonBasis(pose, player, event.getPartialTick());
                    else {
                        pose.translate(0, 1.5D - player.getEyeHeight(), 0);
                        pose.scale(-1, -1, 1);
                    }
                    transformShield(pose, player, event.getPartialTick(), false);
                    SpearPoseTransitions.item(player, "first-off", pose, base, normal, event.getPartialTick());
                    Minecraft.getInstance().getEntityRenderDispatcher().getItemInHandRenderer().renderItem(
                            player, player.getOffhandItem(), ItemDisplayContext.NONE, false, pose,
                            event.getMultiBufferSource(), event.getPackedLight());
                } finally {
                    pose.popPose();
                }
                return;
            }
            if (ShieldSpearClientActions.shield(player.getOffhandItem())) {
                SpearPoseTransitions.firstPersonFallback(event);
                return;
            }
            if (twoHanded) event.setCanceled(true);
            return;
        }
        event.setCanceled(true);
        Minecraft mc = Minecraft.getInstance();
        boolean ge = com.sheralle.knightsedge.util.GeAttackRuntime.isGeItem(player.getMainHandItem());
        boolean standingCarry1P = isStandingGroundCarry1P(player, visual, shield);
        SpearAnimationSamples.Sample sample;
        if (standingCarry1P) {
            // Guarantee 100% identical 1P standing idle & standing move (walk/sprint) hold for both Spear and Ge!
            float walkTime = (player.tickCount + event.getPartialTick()) / 20.0F;
            boolean walking = walkMoving(player, event.getPartialTick());
            String clipName = walking ? (player.isSprinting() ? "sprint" : "walk") : "idle";
            sample = SpearOrdinaryAnimation.sample(clipName, walkTime);
        } else {
            sample = supplied(player, visual, event.getPartialTick());
        }
        PoseStack pose = event.getPoseStack();
        org.joml.Matrix4f base = new org.joml.Matrix4f(pose.last().pose());
        org.joml.Matrix3f normal = new org.joml.Matrix3f(pose.last().normal());
        boolean left = player.getMainArm() == HumanoidArm.LEFT;
        pose.pushPose();
        try {
            // View pitch already belongs to the camera. Never apply third-person aiming again here.
            float cameraEye = player.isFallFlying()
                    ? player.getEyeHeight(net.minecraft.world.entity.Pose.STANDING) : player.getEyeHeight();
            if (player.isFallFlying()) {
                // Lift couched elytra spear/ge cleanly out from behind the hotbar into lower-right crosshair foreground.
                pose.translate(left ? -0.06D : 0.06D, 0.24D, -0.08D);
            }
            pose.translate(0, 1.5D - cameraEye, 0);
            pose.scale(-1, -1, 1);
            if (player.isFallFlying()) {
                Vector3f neck = sample.head().position();
                pose.translate(neck.x / 16, neck.y / 16, neck.z / 16);
                pose.mulPose(Axis.XP.rotationDegrees(90));
                pose.translate(-neck.x / 16, -neck.y / 16, -neck.z / 16);
            }
            pose.pushPose();
            try {
                if (standingCarry1P) {
                    sample = SpearErgonomics.applyOneThirdShaftGrip(sample, false, false, true);
                } else if (isRigidOneThirdCarry(player, visual, event.getPartialTick())) {
                    sample = SpearErgonomics.applyOneThirdShaftGrip(sample, ge, SpearOrdinaryClientActions.crouching(player), true);
                }
                weaponPose(pose, sample, left, ge);
                SpearPoseTransitions.item(player, "first-main", pose, base, normal, event.getPartialTick());
                var itemHandRenderer = mc.getEntityRenderDispatcher().getItemInHandRenderer();
                itemHandRenderer.renderItem(player, player.getMainHandItem(),
                        ItemDisplayContext.NONE, false, pose, event.getMultiBufferSource(), event.getPackedLight());
                SpearAfterimageRenderer.recordAndRender(player, "first-main", player.getMainHandItem(),
                        pose, event.getMultiBufferSource(), event.getPackedLight(), itemHandRenderer);
                WeaponBladeTrailRenderer.recordAndRenderFirstPerson(player, player.getMainHandItem(),
                        pose, event.getMultiBufferSource(), event.getPartialTick());
            } finally {
                pose.popPose();
            }
        } finally {
            pose.popPose();
        }
    }

    private record Motion(float raise, float grip, float thrust) { }
    private record Progress(long sequence, float elapsed) { }

    private static final class Visual {
        private final long sequence;
        private final ItemStack weapon;
        private final int selectedSlot;
        private final boolean local;
        private ItemStack tailStack;
        private float elapsed;
        private long received = clock;
        private boolean ending;
        private boolean authorityRecovery;
        private long endedAt;
        private float retractTicks = RETRACT_TICKS;
        private long holdStarted = Long.MIN_VALUE;
        private SpearAnimationSamples.Sample retractFrom;
        private String retractPrefix = "";

        private Visual(long sequence, Player player) {
            this.sequence = sequence;
            this.weapon = player.getMainHandItem().copy();
            this.selectedSlot = player.getInventory().selected;
            this.local = player == Minecraft.getInstance().player;
        }

        private boolean sameWeapon(Player player) {
            ItemStack held = player.getMainHandItem();
            // Remote equipment packets copy stacks; ignore PoisonAmount/Damage sync mutations and object identity!
            return (!local || player.getInventory().selected == selectedSlot)
                    && sameSpearStack(weapon, held);
        }
    }
}
