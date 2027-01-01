package com.sheralle.knightsedge.client;

import com.sheralle.knightsedge.network.StanceNetwork;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.HitResult;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.client.event.RenderArmEvent;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.util.Locale;

/** Register one physical-client instance. No access to server event state. */
public final class StanceClientEvents {
    private static StanceClientEvents instance;
    private enum Gesture { NONE, VANILLA, MINING, PENDING, HOLD, WAIT, BLOCKED }

    private Gesture gesture = Gesture.NONE;
    private long nextSequence;
    private long sequence;
    private int slot;
    private int level;
    private int ticks;
    private int heartbeatTicks;
    private long clock;
    private long lastStatus;
    private ResourceLocation dimension;
    private ItemStack stack = ItemStack.EMPTY;
    private boolean overlayOwned;
    private InputEvent.InteractionKeyMappingTriggered useDispatch;

    public StanceClientEvents() {
        instance = this;
        ShieldSpearClientActions.init();
        SpearThrustClientActions.init();
        GeHeavySmashClientActions.init();
        StanceNetwork.setClientReceiver(this::receive);
        StanceNetwork.setAimReceiver(StanceAuthorityClientActions::receiveAim);
        PhalanxClientActions.init();
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onMovementInput(MovementInputUpdateEvent event) {
        ShieldSpearClientActions.onMovementInput(event);
        StanceAuthorityClientActions.onMovementInput(event);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onFov(net.minecraftforge.client.event.ComputeFovModifierEvent event) {
        ShieldSpearFov.compensate(event);
    }

    @SubscribeEvent
    public void onCameraAngles(net.minecraftforge.client.event.ViewportEvent.ComputeCameraAngles event) {
        StanceCameraEffect.apply(event);
    }

    public static boolean ownsStanceInput() {
        return instance != null && instance.ownsGesture();
    }

    static void beginThrustGesture(long token) {
        Minecraft mc = Minecraft.getInstance();
        if (instance == null || mc.player == null) return;
        int stance = StanceNetwork.stanceLevel(mc.player.getMainHandItem());
        if (stance == 0) return;
        instance.sequence = token;
        instance.slot = mc.player.getInventory().selected;
        instance.level = stance;
        instance.stack = mc.player.getMainHandItem().copy();
        instance.dimension = mc.level.dimension().location();
        instance.gesture = Gesture.PENDING;
        instance.ticks = instance.heartbeatTicks = 0;
        instance.lastStatus = instance.clock;
    }

    static void finishThrustBuffer(long token) {
        if (instance == null || instance.sequence != token) return;
        Minecraft mc = Minecraft.getInstance();
        instance.clear(mc);
        instance.gesture = mc.options.keyAttack.isDown() ? Gesture.BLOCKED : Gesture.NONE;
    }

    static void cancelThrustGesture(long token) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) StanceAuthorityClientActions.cancelPresentation(mc.player, token);
        if (instance == null || instance.sequence != token) return;
        if (mc.player != null) {
            StanceClientActions.discardVisual(mc.player.getUUID());
            StanceFlexClientActions.discard(mc.player.getUUID());
        }
        finishThrustBuffer(token);
    }

    private static boolean usable(Minecraft mc) {
        return mc.player != null && mc.level != null && mc.getConnection() != null
                && mc.screen == null && mc.isWindowActive() && !mc.isPaused()
                && mc.player.isAlive() && !mc.player.isSpectator() && !mc.player.isPassenger() && !mc.player.isFallFlying()
                && !mc.player.isSleeping() && ShieldSpearClientActions.compatibleUse(mc.player)
                && mc.player.containerMenu == mc.player.inventoryMenu;
    }

    private boolean ownsGesture() {
        return gesture == Gesture.PENDING || gesture == Gesture.HOLD || gesture == Gesture.WAIT;
    }

    private boolean sameContext(Minecraft mc) {
        return usable(mc) && mc.player.getInventory().selected == slot
                && mc.level.dimension().location().equals(dimension)
                && StanceNetwork.stanceLevel(mc.player.getMainHandItem()) == level
                && (SpearThrustClientActions.ownsSequence(sequence)
                ? stack.getItem() == mc.player.getMainHandItem().getItem()
                : ItemStack.isSameItemSameTags(stack, mc.player.getMainHandItem()));
    }

    private void begin(Minecraft mc) {
        if (SpearThrustClientActions.routesGround(mc.player)) return;
        if (gesture != Gesture.NONE) {
            return;
        }
        if (PhalanxClientActions.blocksAttackInput()) {
            return;
        }
        if (StanceAuthorityClientActions.active(mc.player)) { gesture = Gesture.BLOCKED; return; }
        if (!usable(mc) || StanceNetwork.stanceLevel(mc.player.getMainHandItem()) == 0) {
            gesture = Gesture.VANILLA;
            return;
        }
        if (mc.hitResult != null && mc.hitResult.getType() == HitResult.Type.BLOCK) {
            gesture = Gesture.MINING;
            return;
        }
        gesture = Gesture.PENDING;
        SpearOrdinaryClientActions.clear();
        sequence = ++nextSequence;
        slot = mc.player.getInventory().selected;
        stack = mc.player.getMainHandItem().copy();
        level = StanceNetwork.stanceLevel(stack);
        dimension = mc.level.dimension().location();
        ticks = 0;
        heartbeatTicks = 0;
        lastStatus = clock;
        if (mc.gameMode != null) {
            mc.gameMode.stopDestroyBlock();
        }
        send(StanceNetwork.Action.START);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onInteraction(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft mc = Minecraft.getInstance();
        useDispatch = event.isUseItem() && event.getHand() == InteractionHand.MAIN_HAND ? event : null;
        if (event.isUseItem() && event.getHand() == InteractionHand.OFF_HAND && mc.player != null
                && mc.player.getOffhandItem().getItem() instanceof com.sheralle.knightsedge.item.SpearItem) {
            event.setCanceled(true);
            event.setSwingHand(false);
            return;
        }
        if (ShieldSpearClientActions.onInteraction(event)) return;
        if (RidingSurgeClientActions.onInteraction(event)) return;
        if (PhantomFlurryClientActions.onInteraction(event)) return;
        if (GeHeavySmashClientActions.onInteraction(event)) return;
        if (SpearThrustClientActions.onInteraction(event)) return;
        if (event.isAttack() && mc.player != null
                && mc.player.getMainHandItem().getItem() instanceof com.sheralle.knightsedge.item.SpearItem
                && mc.hitResult != null && mc.hitResult.getType() == HitResult.Type.BLOCK) {
            if (mc.player.isPassenger() && mc.player.getXRot() >= 15.0F) {
                MountedSpearClientActions.onInput(event);
            } else if (gesture == Gesture.NONE) {
                begin(mc);
            }
            event.setCanceled(true);
            event.setSwingHand(false);
            if (mc.gameMode != null) mc.gameMode.stopDestroyBlock();
            return;
        }
        if (event.isUseItem() && event.getHand() == InteractionHand.MAIN_HAND && mc.player != null
                && mc.player.getMainHandItem().getItem() instanceof com.sheralle.knightsedge.item.SpearItem
                && (mc.hitResult == null || mc.hitResult.getType() == HitResult.Type.MISS)) {
            // Do not cancel dispatch: item use still selects the authoritative skill/shield path.
            event.setSwingHand(false);
        }
        if (event.isAttack()) {
            if (StanceAuthorityClientActions.active(mc.player) && !ownsGesture()) {
                event.setCanceled(true); event.setSwingHand(false); return;
            }
            if (MountedSpearClientActions.onInput(event)) return;
            if (SpearOrdinaryClientActions.onFlightInput(event)) return;
            if (PhalanxClientActions.blocksAttackInput()) {
                event.setCanceled(true);
                event.setSwingHand(false);
                return;
            }
            PhalanxClientActions.discardLocalRecovery();
            begin(mc);
            if (ownsGesture() || gesture == Gesture.BLOCKED
                    || gesture == Gesture.MINING && (mc.hitResult == null
                    || mc.hitResult.getType() != HitResult.Type.BLOCK)) {
                event.setCanceled(true);
                event.setSwingHand(false);
            }
        } else if (event.isUseItem()) {
            // D06 common use routing owns MAIN_HAND PASS -> OFF_HAND shield use.
            if (mc.player != null && ShieldSpearClientActions.groundPriority(mc.player)) return;
            if (ownsGesture()) {
                // CANCEL must precede a possible new ground-phalanx START.
                abandon(mc);
            }
            PhalanxClientActions.onInteraction(event);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onOffhandSpearUse(PlayerInteractEvent event) {
        if (!(event instanceof PlayerInteractEvent.RightClickItem
                || event instanceof PlayerInteractEvent.RightClickBlock
                || event instanceof PlayerInteractEvent.EntityInteract
                || event instanceof PlayerInteractEvent.EntityInteractSpecific)
                || !event.getLevel().isClientSide() || event.getEntity() != Minecraft.getInstance().player
                || event.getHand() != InteractionHand.OFF_HAND
                || !(event.getEntity().getOffhandItem().getItem() instanceof com.sheralle.knightsedge.item.SpearItem)) return;
        // MAIN_HAND block/container priority is already resolved; the disabled spear hand never consumes a stack.
        event.setCancellationResult(net.minecraft.world.InteractionResult.CONSUME);
        event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onSpearMining(PlayerInteractEvent.LeftClickBlock event) {
        Minecraft mc = Minecraft.getInstance();
        if (!event.getLevel().isClientSide() || event.getEntity() != mc.player
                || !(event.getEntity().getMainHandItem().getItem() instanceof com.sheralle.knightsedge.item.SpearItem)) return;
        event.setUseBlock(net.minecraftforge.eventbus.api.Event.Result.DENY);
        event.setUseItem(net.minecraftforge.eventbus.api.Event.Result.DENY);
        event.setCanceled(true);
    }

    @SubscribeEvent
    public void onUseItem(PlayerInteractEvent.RightClickItem event) {
        ShieldSpearClientActions.onUsePath(event);
        PhalanxClientActions.onUsePath(event);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public void onSelectedSkillItem(PlayerInteractEvent.RightClickItem event) {
        suppressSelectedSkillSwing(event);
        Minecraft mc = Minecraft.getInstance();
        if (event.getEntity() == mc.player && event.getLevel().isClientSide()
                && event.getHand() == InteractionHand.MAIN_HAND && event.isCanceled()
                && event.getCancellationResult().consumesAction()
                && event.getItemStack().getItem() instanceof com.sheralle.knightsedge.item.SpearItem
                && !ShieldSpearClientActions.groundPriority(mc.player)) {
            // startUseItem's item-only branch ignores Input.shouldSwingHand. CONSUME sends use without swing.
            event.setCancellationResult(net.minecraft.world.InteractionResult.CONSUME);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public void onSelectedSkillEntity(PlayerInteractEvent.EntityInteract event) {
        if (event.isCanceled() && event.getCancellationResult() == net.minecraft.world.InteractionResult.CONSUME) {
            suppressSelectedSkillSwing(event);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public void onSelectedSkillSpecific(PlayerInteractEvent.EntityInteractSpecific event) {
        suppressSelectedSkillSwing(event);
    }

    private void suppressSelectedSkillSwing(PlayerInteractEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (useDispatch == null || !event.isCanceled()
                || event.getCancellationResult() != net.minecraft.world.InteractionResult.CONSUME
                || event.getEntity() != mc.player || !event.getLevel().isClientSide()
                || event.getHand() != InteractionHand.MAIN_HAND || mc.player == null
                || !(mc.player.getMainHandItem().getItem() instanceof com.sheralle.knightsedge.item.SpearItem)
                || ShieldSpearClientActions.groundPriority(mc.player) || mc.player.isFallFlying()) return;
        if (mc.player.isPassenger()
                && !(mc.player.getVehicle() instanceof net.minecraft.world.entity.animal.horse.Horse)
                && !(mc.player.getVehicle() instanceof net.minecraft.world.entity.animal.Pig)) return;
        // Only the selected skill-use path: block/refill and ground shield routing already won otherwise.
        // Keep server cooldown rejection authoritative; successful skills animate from their status packet.
        useDispatch.setSwingHand(false);
    }

    @SubscribeEvent
    public void onUseEntity(PlayerInteractEvent.EntityInteract event) {
        PhalanxClientActions.onUsePath(event);
    }

    @SubscribeEvent
    public void onUseEntitySpecific(PlayerInteractEvent.EntityInteractSpecific event) {
        PhalanxClientActions.onUsePath(event);
    }

    @SubscribeEvent
    public void onMouse(InputEvent.MouseButton.Post event) {
        ShieldSpearClientActions.onMouse(event);
        PhalanxClientActions.onMouse(event);
        if (Minecraft.getInstance().options.keyAttack.matchesMouse(event.getButton()))
            SpearThrustClientActions.physicalEdge(event.getAction());
        if (Minecraft.getInstance().options.keyUse.matchesMouse(event.getButton()))
            GeHeavySmashClientActions.physicalEdge(event.getAction());
        if (event.getAction() == org.lwjgl.glfw.GLFW.GLFW_RELEASE
                && Minecraft.getInstance().options.keyAttack.matchesMouse(event.getButton())) {
            SpearOrdinaryClientActions.releaseFlight();
            MountedSpearClientActions.release();
        }
    }

    @SubscribeEvent
    public void onKey(InputEvent.Key event) {
        ShieldSpearClientActions.onKey(event);
        PhalanxClientActions.onKey(event);
        if (Minecraft.getInstance().options.keyAttack.matches(event.getKey(), event.getScanCode()))
            SpearThrustClientActions.physicalEdge(event.getAction());
        if (Minecraft.getInstance().options.keyUse.matches(event.getKey(), event.getScanCode()))
            GeHeavySmashClientActions.physicalEdge(event.getAction());
        if (event.getAction() == org.lwjgl.glfw.GLFW.GLFW_RELEASE
                && Minecraft.getInstance().options.keyAttack.matches(event.getKey(), event.getScanCode())) {
            SpearOrdinaryClientActions.releaseFlight();
            MountedSpearClientActions.release();
        }
    }

    @SubscribeEvent
    public void onRenderHand(RenderHandEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getHand() == InteractionHand.OFF_HAND && mc.player != null
                && StanceFlexClientActions.hideShield(mc.player, event.getPartialTick())) {
            event.setCanceled(true);
            return;
        }
        if (StanceFlexClientActions.renderHand(event)) return;
        PhalanxClientActions.renderHands(event);
    }

    @SubscribeEvent
    public void onRenderArm(RenderArmEvent event) {
        if (event.getPlayer().getMainHandItem().getItem() instanceof com.sheralle.knightsedge.item.SpearItem) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onPlayerRenderEnd(RenderPlayerEvent.Post event) {
        PhalanxClientActions.restoreModel(event.getRenderer().getModel());
        StanceAuthorityClientActions.restoreRoot(event.getEntity());
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onPlayerRenderStart(RenderPlayerEvent.Pre event) {
        StanceAuthorityClientActions.prepareRoot(event.getEntity());
        StanceChargeEffects.captureRoot(event.getEntity(), event.getPoseStack());
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.START) {
            useDispatch = null;
            SpearThrustClientActions.tick();
            StanceAuthorityClientActions.tick();
            ShieldSpearClientActions.beginTick();
            return;
        }
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        clock++;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && mc.gameMode != null && mc.gameMode.isDestroying()
                && mc.player.getMainHandItem().getItem() instanceof com.sheralle.knightsedge.item.SpearItem) {
            mc.gameMode.stopDestroyBlock();
        }
        ShieldSpearClientActions.tick();
        PhalanxClientActions.tick();
        GeHeavySmashClientActions.tick();
        StanceClientActions.tick();
        SpearOrdinaryClientActions.tick();
        GeAttackFlexClientActions.tick();
        MountedSpearClientActions.tick();
        RidingSurgeClientActions.tick();
        PhantomFlurryClientActions.tick();
        boolean down = mc.options.keyAttack.isDown();
        if (SpearThrustClientActions.routesGround(mc.player) || SpearThrustClientActions.ownsInput()) {
            // The new channel alone owns press/release/heartbeat; keep authority progress rendering.
            StanceChargeEffects.tick();
            StanceFlexClientActions.tick();
            return;
        }
        if (ownsGesture()) {
            if (!sameContext(mc) || clock - lastStatus > 60) {
                abandon(mc);
            } else if (!down && gesture != Gesture.WAIT) {
                send(StanceNetwork.Action.RELEASE);
                gesture = Gesture.WAIT;
                lastStatus = clock;
                clearOverlay(mc);
            } else if (gesture != Gesture.WAIT && ++heartbeatTicks >= 10) {
                heartbeatTicks = 0;
                send(StanceNetwork.Action.KEEP_ALIVE);
            }
        }
        // WAIT is bounded but retained until the authoritative tap/hold verdict arrives.
        if (!down && !ownsGesture()) {
            gesture = Gesture.NONE;
        } else if (down && gesture == Gesture.NONE) {
            begin(mc);
        }
        StanceChargeEffects.tick();
        StanceFlexClientActions.tick();
    }

    private void send(StanceNetwork.Action action) {
        StanceNetwork.send(new StanceNetwork.Input(action, sequence, slot, level, dimension));
    }

    private void abandon(Minecraft mc) {
        if (SpearThrustClientActions.ownsSequence(sequence)) {
            SpearThrustClientActions.cancel();
            return;
        }
        if (mc.getConnection() != null && sequence > 0) {
            send(StanceNetwork.Action.CANCEL);
        }
        if (mc.player != null) {
            StanceClientActions.cancelLocal(mc.player.getUUID());
        }
        clear(mc);
        gesture = Gesture.BLOCKED;
    }

    private void receive(StanceNetwork.Status status) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !mc.level.dimension().location().equals(status.dimension())) {
            return;
        }
        boolean local = mc.player != null && status.playerId().equals(mc.player.getUUID());
        boolean authority = status.revision() > 0;
        if (authority) {
            if (!StanceAuthorityClientActions.receive(status)) return;
            StanceClientActions.receive(status);
        }
        if (!local) {
            if (!authority) StanceClientActions.receive(status);
            return;
        }
        if (!ownsGesture() || sequence != status.sequence()) {
            return;
        }
        if (!sameContext(mc)) {
            abandon(mc);
            return;
        }
        lastStatus = clock;
        if (!authority) StanceClientActions.receive(status);
        switch (status.phase()) {
            case PREPARE, CHARGING -> {
                if (status.level() != level) {
                    abandon(mc);
                    return;
                }
                ticks = Math.max(0, Math.min(status.ticks(), StanceNetwork.fullChargeTicks(level)));
                if (gesture != Gesture.WAIT) {
                    gesture = status.phase() == StanceNetwork.Phase.CHARGING ? Gesture.HOLD : Gesture.PENDING;
                }
            }
            case TAP -> {
                // TAP only hands the buffer to SpearThrustNetwork. No vanilla damage/swing fallback.
                finishThrustBuffer(status.sequence());
            }
            case RELEASE, RECOVER, END, CANCEL -> {
                clear(mc);
                gesture = mc.options.keyAttack.isDown() ? Gesture.BLOCKED : Gesture.NONE;
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onRenderGui(RenderGuiEvent.Pre event) {
        // Keep stance HUD clean without actionbar text overlays.
    }

    private void clearOverlay(Minecraft mc) {
        if (overlayOwned) {
            mc.gui.setOverlayMessage(Component.empty(), false);
            overlayOwned = false;
        }
    }

    private void clear(Minecraft mc) {
        clearOverlay(mc);
        gesture = Gesture.NONE;
        sequence = 0;
        stack = ItemStack.EMPTY;
        dimension = null;
        ticks = 0;
        heartbeatTicks = 0;
    }

    @SubscribeEvent
    public void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        SpearThrustClientActions.clear();
        GeHeavySmashClientActions.clear();
        clear(Minecraft.getInstance());
        StanceAuthorityClientActions.clear();
        StanceCameraEffect.clear();
        StanceClientActions.clear();
        PhalanxClientActions.clear();
        SpearOrdinaryClientActions.clear();
        MountedSpearClientActions.clear();
        ShieldSpearClientActions.reset();
    }
}
