package com.sheralle.knightsedge.client;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.sheralle.knightsedge.casting.CastingAssemblyLayout;
import com.sheralle.knightsedge.casting.CastingFuelBlockV009;
import com.sheralle.knightsedge.casting.CastingModuleBlock;
import com.sheralle.knightsedge.casting.CastingPipeBlock;
import com.sheralle.knightsedge.casting.CastingRegistry;
import com.sheralle.knightsedge.casting.CastingStructureV009;
import com.sheralle.knightsedge.casting.CastingTankBlockV009;
import com.sheralle.knightsedge.casting.CastingValveModuleBlockV035;
import com.sheralle.knightsedge.client.casting.CastingPonderRendererV009;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/**
 * Interactive Create-Ponder-style 3D animated multiblock construction guide for the Knight's Edge Casting Furnace.
 * Renders real Minecraft block models on a floating slate Ponder island with step-by-step drop-in animations,
 * 3D wireframe highlights, screen-projected leader-line callouts, live H2/H3/H4 height switching,
 * drag-to-orbit camera, scroll zoom, and a clickable segmented playback timeline.
 */
public final class FurnacePonderScreen extends Screen {
    public static final int STEP_COUNT = 6;
    public static final float STEP_DURATION_SEC = 4.2F;
    public static final float TOTAL_DURATION_SEC = STEP_COUNT * STEP_DURATION_SEC;

    private static final int COL_BG_TOP      = 0xE6110F0E;
    private static final int COL_BG_BOT      = 0xF01C1612;
    private static final int COL_PANEL_BG    = 0xEB221B16;
    private static final int COL_PANEL_EDGE  = 0xFFC59343;
    private static final int COL_BRONZE_DIM  = 0xFF7B5723;
    private static final int COL_TEXT_HI     = 0xFFFFF4DC;
    private static final int COL_TEXT_BODY   = 0xFFE3D5BC;
    private static final int COL_TEXT_MUTED  = 0xFFA8967B;
    private static final int COL_AMBER       = 0xFFE59A2E;
    private static final int COL_CRIMSON     = 0xFFA83232;
    private static final int COL_JADE        = 0xFF3E9478;
    private static final int COL_CYAN        = 0xFF4CA8C7;

    private final Screen parent;
    private int furnaceHeight; // 2, 3, or 4
    private float timelineSec = 0.0F;
    private boolean playing = true;
    private long lastFrameNs = 0L;

    // Interactive 3D camera (isometric Create-Ponder framing)
    private float userYawOffset = 0.0F;
    private float userPitchOffset = 0.0F;
    private float camZoom = 1.0F;
    private boolean dragging = false;
    private double lastDragX = 0.0D;
    private double lastDragY = 0.0D;

    private final List<BlockEntry> sceneBlocks = new ArrayList<>();
    private final List<ButtonBox> buttons = new ArrayList<>();
    private int barX, barY, barW, barH;

    public record BlockEntry(
            int x, int y, int z,
            BlockState state,
            ItemStack fallbackItem,
            int appearStep,
            float appearOrder,
            boolean isPlatform
    ) {}

    private record ButtonBox(String id, int x, int y, int w, int h, Component label, boolean active) {
        boolean contains(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    public FurnacePonderScreen(Screen parent, int initialHeight) {
        super(Component.translatable("ponder.knights_edge.furnace.title"));
        this.parent = parent;
        this.furnaceHeight = Mth.clamp(initialHeight, 2, 4);
        rebuildSceneBlocks();
    }

    public void setStepAndPause(int stepIndex, boolean shouldPlay) {
        int clamped = Mth.clamp(stepIndex, 0, STEP_COUNT - 1);
        this.timelineSec = clamped * STEP_DURATION_SEC + 0.02F;
        this.playing = shouldPlay;
        this.lastFrameNs = System.nanoTime();
    }

    public void setFurnaceHeight(int height) {
        int next = Mth.clamp(height, 2, 4);
        if (next != this.furnaceHeight) {
            this.furnaceHeight = next;
            rebuildSceneBlocks();
        }
    }

    public int getFurnaceHeight() {
        return this.furnaceHeight;
    }

    public int currentStep() {
        return Mth.clamp((int) (timelineSec / STEP_DURATION_SEC), 0, STEP_COUNT - 1);
    }

    private float stepLocalTime() {
        return timelineSec - currentStep() * STEP_DURATION_SEC;
    }

    /**
     * Builds the exact 100% real in-game CastingStructureV009 + Valve + Pipe + Table/Cooler multiblock blueprint.
     * Matches CastingStructureV009 (front=SOUTH, mirrored=false) and CastingValveModuleBlockV035 / CastingLowAdapterV018.
     */
    public static List<BlockEntry> buildBlueprint(int height) {
        int h = Mth.clamp(height, 2, 4);
        List<BlockEntry> out = new ArrayList<>();

        // Floating 7x7 Create-Ponder base island at y = -1 (x in -4..2, z in -4..2)
        for (int z = -4; z <= 2; z++) {
            for (int x = -4; x <= 2; x++) {
                boolean checker = ((x + z) & 1) == 0;
                BlockState floor = checker
                        ? Blocks.DEEPSLATE_TILES.defaultBlockState()
                        : Blocks.POLISHED_DEEPSLATE.defaultBlockState();
                float dist = (float) Math.hypot(x + 1.0, z + 1.0) * 0.06F;
                out.add(new BlockEntry(x, -1, z, floor, ItemStack.EMPTY, 0, dist, true));
            }
        }

        // Real furnace cells directly from authoritative CastingStructureV009.layout(h, SOUTH, false)!
        CastingStructureV009.Layout layout = CastingStructureV009.layout(h, Direction.SOUTH, false);
        boolean useTank = h >= 3;
        BlockState brick = Blocks.DEEPSLATE_BRICKS.defaultBlockState();
        BlockState fuelState = CastingRegistry.FUEL_PORT.get().defaultBlockState()
                .setValue(CastingFuelBlockV009.FACING, Direction.SOUTH);
        BlockState bellowsState = CastingRegistry.MODULES.get(CastingAssemblyLayout.Role.BELLOWS).get().defaultBlockState()
                .setValue(CastingModuleBlock.FACING, Direction.SOUTH)
                .setValue(CastingModuleBlock.ORIENTATION, Direction.SOUTH);
        BlockState matState = CastingRegistry.MODULES.get(CastingAssemblyLayout.Role.MATERIAL).get().defaultBlockState()
                .setValue(CastingModuleBlock.FACING, Direction.SOUTH)
                .setValue(CastingModuleBlock.ORIENTATION, Direction.SOUTH);
        BlockState fluxState = CastingRegistry.MODULES.get(CastingAssemblyLayout.Role.FLUX).get().defaultBlockState()
                .setValue(CastingModuleBlock.FACING, Direction.UP)
                .setValue(CastingModuleBlock.ORIENTATION, Direction.SOUTH);
        BlockState tankLower = CastingRegistry.TANK.get().defaultBlockState()
                .setValue(CastingTankBlockV009.HALF, DoubleBlockHalf.LOWER);
        BlockState tankUpper = CastingRegistry.TANK.get().defaultBlockState()
                .setValue(CastingTankBlockV009.HALF, DoubleBlockHalf.UPPER);

        for (CastingStructureV009.Cell cell : layout.cells()) {
            BlockPos off = cell.offset();
            int x = off.getX(), y = off.getY(), z = off.getZ();
            BlockState st;
            int step;
            float order;

            if (cell.role() == CastingStructureV009.Role.FUEL) {
                st = fuelState;
                step = 0;
                order = 0.72F;
            } else if (cell.role() == CastingStructureV009.Role.BELLOWS) {
                st = bellowsState;
                step = 0;
                order = 0.90F;
            } else if (cell.role() == CastingStructureV009.Role.MATERIAL) {
                st = matState;
                step = 2;
                order = 0.76F;
            } else if (cell.role() == CastingStructureV009.Role.FLUX) {
                st = fluxState;
                step = 2;
                order = 0.92F;
            } else if (useTank && cell.tankCandidate()) {
                st = (y == 2) ? tankLower : tankUpper;
                step = 2;
                order = 1.05F + (y - 2) * 0.16F;
            } else {
                st = brick;
                if (y == 0) {
                    step = 0;
                    order = 0.28F + (x + 1) * 0.06F + (z + 2) * 0.08F;
                } else if (y < h - 1) {
                    step = 1;
                    order = 0.10F + (y - 1) * 0.35F + (x + 1) * 0.06F + (z + 2) * 0.07F;
                } else {
                    step = 2;
                    order = 0.10F + (x + 1) * 0.06F + (z + 2) * 0.07F;
                }
            }
            out.add(new BlockEntry(x, y, z, st, ItemStack.EMPTY, step, order, false));
        }

        // Step 3: Copper Valve at (-2, 0, -2) (exact CastingValveModuleBlockV035.position!)
        BlockState valveState = CastingRegistry.VALVE.get().defaultBlockState()
                .setValue(CastingValveModuleBlockV035.FACING, Direction.SOUTH)
                .setValue(CastingValveModuleBlockV035.MIRRORED, false);
        out.add(new BlockEntry(-2, 0, -2, valveState, new ItemStack(CastingRegistry.VALVE.get()), 3, 0.25F, false));

        // Step 3: Pouring Pipe column exiting WEST from CastingLowAdapterV018.output -> (-2, outY..1, -1)
        int outY = (useTank && h > 2) ? 2 : (h - 1);
        BlockState elbowPipe = CastingRegistry.PIPE.get().defaultBlockState()
                .setValue(CastingPipeBlock.IN, Direction.EAST)
                .setValue(CastingPipeBlock.OUT, Direction.DOWN)
                .setValue(CastingPipeBlock.CONNECTOR, false);
        BlockState downPipe = CastingRegistry.PIPE.get().defaultBlockState()
                .setValue(CastingPipeBlock.IN, Direction.UP)
                .setValue(CastingPipeBlock.OUT, Direction.DOWN)
                .setValue(CastingPipeBlock.CONNECTOR, false);
        out.add(new BlockEntry(-2, outY, -1, elbowPipe, ItemStack.EMPTY, 3, 0.62F, false));
        for (int py = outY - 1; py >= 1; py--) {
            out.add(new BlockEntry(-2, py, -1, downPipe, ItemStack.EMPTY, 3, 0.85F + (outY - 1 - py) * 0.18F, false));
        }

        // Step 4: Casting Table directly below pipe at (-2, 0, -1) + companion Cooler preview at (-3, 0, -1)
        BlockState tableState = CastingRegistry.TABLE.get().defaultBlockState();
        out.add(new BlockEntry(-2, 0, -1, tableState, ItemStack.EMPTY, 4, 0.30F, false));
        if (useTank) {
            BlockState coolerState = CastingRegistry.COOLER.get().defaultBlockState();
            out.add(new BlockEntry(-3, 0, -1, coolerState, ItemStack.EMPTY, 4, 0.72F, false));
        }

        return out;
    }

    private void rebuildSceneBlocks() {
        sceneBlocks.clear();
        sceneBlocks.addAll(buildBlueprint(this.furnaceHeight));
    }

    @Override
    protected void init() {
        super.init();
        this.lastFrameNs = System.nanoTime();
        rebuildLayout();
    }

    private void rebuildLayout() {
        buttons.clear();
        int hudY = this.height - 34;
        int bx = 14;
        int bh = 20;
        buttons.add(new ButtonBox("prev", bx, hudY, 24, bh, Component.literal("◀"), false));
        bx += 27;
        buttons.add(new ButtonBox("play", bx, hudY, 26, bh, Component.literal(playing ? "⏸" : "▶"), playing));
        bx += 29;
        buttons.add(new ButtonBox("next", bx, hudY, 24, bh, Component.literal("▶"), false));
        bx += 27;
        buttons.add(new ButtonBox("replay", bx, hudY, 24, bh, Component.literal("↺"), false));
        bx += 32;

        int backW = 68;
        int backX = this.width - 14 - backW;
        buttons.add(new ButtonBox("back", backX, hudY, backW, bh, Component.translatable("ponder.knights_edge.btn.back"), false));

        this.barX = bx;
        this.barY = hudY + 5;
        this.barW = Math.max(80, backX - 12 - bx);
        this.barH = 10;

        // Top-right Height Selector Pills: H2 / H3 / H4
        int ty = 12;
        int pw = 42;
        int startX = this.width - 14 - (pw * 3 + 8);
        for (int h = 2; h <= 4; h++) {
            buttons.add(new ButtonBox("h" + h, startX + (h - 2) * (pw + 4), ty, pw, 18,
                    Component.translatable("ponder.knights_edge.height_tag", h), furnaceHeight == h));
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        if (this.minecraft != null) {
            this.minecraft.setScreen(this.parent);
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        long nowNs = System.nanoTime();
        float dt = lastFrameNs > 0L ? Mth.clamp((nowNs - lastFrameNs) / 1.0E9F, 0.0F, 0.10F) : 0.016F;
        lastFrameNs = nowNs;
        if (playing) {
            timelineSec += dt;
            if (timelineSec >= TOTAL_DURATION_SEC) {
                timelineSec -= TOTAL_DURATION_SEC;
            }
        }
        rebuildLayout();

        // 1. Rich Create-Ponder Dark Atelier Backdrop
        g.fillGradient(0, 0, this.width, this.height, COL_BG_TOP, COL_BG_BOT);
        // Subtle top & bottom bronze architectural hairlines
        g.fill(0, 38, this.width, 39, 0x44C59343);
        g.fill(0, this.height - 44, this.width, this.height - 43, 0x55C59343);

        // 2. Render Interactive 3D Isometric Furnace Multiblock Scene
        int step = currentStep();
        float localT = stepLocalTime();
        float autoYaw = computeStepBaseYaw(step, localT);
        float autoPitch = computeStepBasePitch(step, localT);
        float camYaw = autoYaw + userYawOffset;
        float camPitch = Mth.clamp(autoPitch + userPitchOffset, 10.0F, 68.0F);
        float centerX = this.width * 0.57F;
        float centerY = this.height * 0.54F;
        float scale = Math.min(this.width, this.height) * 0.088F * camZoom;

        Matrix4f sceneMat = render3DScene(g, centerX, centerY, scale, camYaw, camPitch,
                this.sceneBlocks, this.furnaceHeight, step, localT, timelineSec, true);

        // 3. Bring all 2D Ponder HUD & Callouts strictly in front of 3D depth layer (Z = +520)
        g.flush();
        g.pose().pushPose();
        g.pose().translate(0.0F, 0.0F, 520.0F);

        renderTopHeader(g, step);
        renderProjectedCallout(g, sceneMat, step, localT);
        renderBottomHud(g, mouseX, mouseY, step);

        g.pose().popPose();
    }

    /**
     * Reusable 3D Ponder scene renderer — used BOTH fullscreen in FurnacePonderScreen
     * AND embedded live inside KnightsHandbookScreen Chapter 7!
     */
    public static Matrix4f render3DScene(GuiGraphics g, float centerX, float centerY, float scale,
                                         float yawDeg, float pitchDeg,
                                         List<BlockEntry> blocks, int furnaceHeight,
                                         int activeStep, float stepLocalSec, float totalSec,
                                         boolean drawWireframeHighlights) {
        g.flush();
        Minecraft mc = Minecraft.getInstance();
        BlockRenderDispatcher brd = mc.getBlockRenderer();
        ItemRenderer ir = mc.getItemRenderer();
        MultiBufferSource.BufferSource buf = mc.renderBuffers().bufferSource();

        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(true);
        RenderSystem.enableBlend();
        Lighting.setupFor3DItems();

        PoseStack pose = g.pose();
        pose.pushPose();
        pose.translate(centerX, centerY, 260.0F);
        pose.scale(scale, -scale, scale);
        pose.mulPose(Axis.XP.rotationDegrees(pitchDeg));
        pose.mulPose(Axis.YP.rotationDegrees(yawDeg));
        // Center the 3x3 + left valve/pipe assembly nicely around the pivot!
        float midY = furnaceHeight * 0.48F;
        pose.translate(0.65F, -midY, 1.05F);

        Matrix4f capturedSceneMat = new Matrix4f(pose.last().pose());

        // Step 6 (activeStep >= 5): Furnace has FORMED — render the 100% genuine sculpted
        // CastingWallModelsV009 + CastingFurnaceModelsV009 multiblock (matching in-game formed furnace)!
        boolean showFormedMultiblock = (activeStep >= 5);
        boolean renderedFormed = false;
        if (showFormedMultiblock) {
            renderedFormed = CastingPonderRendererV009.renderFormedFurnace(
                    furnaceHeight, furnaceHeight >= 3, totalSec, pose, buf);
        }

        for (BlockEntry b : blocks) {
            if (b.appearStep() > activeStep) continue;
            // When the genuine formed multiblock is rendered, skip the raw unformed furnace/pipe cells
            // while keeping the floating Ponder slate island, external Copper Valve, Casting Table & Cooler!
            if (renderedFormed && !b.isPlatform()) {
                boolean isFurnaceCore = b.x() >= -1 && b.x() <= 1 && b.z() >= -2 && b.z() <= 0 && b.y() >= 0;
                boolean isPipeCol = b.state().is(CastingRegistry.PIPE.get());
                if (isFurnaceCore || isPipeCol) continue;
            }
            float dropY = 0.0F;
            float alphaScale = 1.0F;
            if (b.appearStep() == activeStep) {
                float start = b.appearOrder() * 0.72F;
                float u = Mth.clamp((stepLocalSec - start) / 0.48F, 0.0F, 1.0F);
                if (u <= 0.001F) continue;
                float eased = 1.0F - (1.0F - u) * (1.0F - u) * (1.0F - u);
                dropY = (1.0F - eased) * (b.isPlatform() ? -0.75F : 1.35F);
                alphaScale = Mth.lerp(eased, b.isPlatform() ? 0.65F : 0.72F, 1.0F);
            }

            pose.pushPose();
            pose.translate(b.x(), b.y() + dropY, b.z());
            if (alphaScale < 0.999F) {
                pose.translate(0.5F, 0.5F, 0.5F);
                pose.scale(alphaScale, alphaScale, alphaScale);
                pose.translate(-0.5F, -0.5F, -0.5F);
            }

            if (CastingPonderRendererV009.renderStandaloneModule(b.state(), pose, buf)) {
                // Rendered exact real frozen standalone module model!
            } else if (b.state().getRenderShape() == RenderShape.MODEL) {
                brd.renderSingleBlock(b.state(), pose, buf, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
            } else if (!b.fallbackItem().isEmpty()) {
                // ENTITYBLOCK_ANIMATED (Copper Valve) uses its genuine frozen 3D custom item model!
                pose.translate(0.5F, 0.5F, 0.5F);
                ir.renderStatic(b.fallbackItem(), ItemDisplayContext.NONE,
                        LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, pose, buf, mc.level, 0);
            }
            pose.popPose();
        }

        // Step 5 (Final Ignition & Pouring): Subtle molten stream pulse indicator
        if (activeStep >= 5 && !renderedFormed) {
            float pulse = 0.55F + 0.45F * Mth.sin(totalSec * 5.2F);
            renderMoltenEmberGlow(pose, buf, furnaceHeight, pulse);
        }

        // Create-Ponder Signature 3D Wireframe Highlight Box around current step's focus block(s)!
        if (drawWireframeHighlights) {
            renderStepHighlightBox(pose, buf, furnaceHeight, activeStep, totalSec);
        }

        buf.endBatch();
        pose.popPose();
        Lighting.setupForFlatItems();
        return capturedSceneMat;
    }

    private static void renderMoltenEmberGlow(PoseStack pose, MultiBufferSource.BufferSource buf,
                                              int h, float pulse) {
        VertexConsumer lines = buf.getBuffer(RenderType.lines());
        // Glowing hearth firebox highlight at Fuel Port (0,0,0)
        LevelRenderer.renderLineBox(pose, lines,
                0.08D, 0.08D, 0.92D, 0.92D, 0.85D, 1.04D,
                1.0F, 0.52F + 0.28F * pulse, 0.08F, 0.95F);
        // Flowing molten stream indicator from left pipe down into Casting Table (-2, 0..outY, -1)
        int outY = (h >= 3) ? 2 : 1;
        LevelRenderer.renderLineBox(pose, lines,
                -1.66D, 0.72D, -0.66D, -1.34D, outY + 0.55D, -0.34D,
                1.0F, 0.68F, 0.14F, 0.65F + 0.30F * pulse);
    }

    private static void renderStepHighlightBox(PoseStack pose, MultiBufferSource.BufferSource buf,
                                               int h, int step, float totalSec) {
        VertexConsumer lines = buf.getBuffer(RenderType.lines());
        float pulse = 0.65F + 0.35F * Mth.sin(totalSec * 5.0F);
        float pad = 0.04F;
        switch (step) {
            case 0 -> {
                // Fuel Port (0,0,0) + Bellows (1,0,0)
                LevelRenderer.renderLineBox(pose, lines,
                        -pad, -pad, -pad, 2.0D + pad, 1.0D + pad, 1.0D + pad,
                        1.0F, 0.78F, 0.22F, pulse);
            }
            case 1 -> {
                // 3x3 Furnace Shell Walls
                LevelRenderer.renderLineBox(pose, lines,
                        -1.0D - pad, 0.0D - pad, -2.0D - pad, 2.0D + pad, h + pad, 1.0D + pad,
                        0.95F, 0.68F, 0.28F, pulse * 0.85F);
            }
            case 2 -> {
                // Top Material Port (0, h-1, 0) + Flux Port (1, h-1, 0)
                LevelRenderer.renderLineBox(pose, lines,
                        -pad, (h - 1) - pad, -pad, 2.0D + pad, h + pad, 1.0D + pad,
                        1.0F, 0.80F, 0.25F, pulse);
                // Optional Tank column (0, 2..h-1, -1) for H3/H4
                if (h >= 3) {
                    LevelRenderer.renderLineBox(pose, lines,
                            -pad, 2.0D - pad, -1.0D - pad, 1.0D + pad, h + pad, 0.0D + pad,
                            0.32F, 0.84F, 0.96F, pulse);
                }
            }
            case 3 -> {
                // Copper Valve (-2, 0, -2) + Pipe Column (-2, 1..outY, -1)
                int outY = (h >= 3) ? 2 : 1;
                LevelRenderer.renderLineBox(pose, lines,
                        -2.0D - pad, -pad, -2.0D - pad, -1.0D + pad, 1.0D + pad, -1.0D + pad,
                        0.96F, 0.56F, 0.20F, pulse);
                LevelRenderer.renderLineBox(pose, lines,
                        -2.0D - pad, 1.0D - pad, -1.0D - pad, -1.0D + pad, (outY + 1) + pad, 0.0D + pad,
                        0.98F, 0.82F, 0.30F, pulse);
            }
            case 4 -> {
                // Casting Table (-2, 0, -1) (+ Cooler at -3, 0, -1 for H>=3)
                double minX = (h >= 3) ? -3.0D - pad : -2.0D - pad;
                LevelRenderer.renderLineBox(pose, lines,
                        minX, -pad, -1.0D - pad, -1.0D + pad, 1.0D + pad, 0.0D + pad,
                        0.28F, 0.88F, 0.64F, pulse);
            }
            default -> {
                // Completed Furnace Outline
                LevelRenderer.renderLineBox(pose, lines,
                        -1.0D - pad, -pad, -2.0D - pad, 2.0D + pad, h + pad, 1.0D + pad,
                        1.0F, 0.72F, 0.24F, pulse * 0.75F);
            }
        }
    }

    private float computeStepBaseYaw(int step, float localT) {
        float u = easeInOut(Mth.clamp(localT / 1.1F, 0.0F, 1.0F));
        return switch (step) {
            case 0 -> -34.0F + Mth.sin(localT * 0.45F) * 4.0F;
            case 1 -> Mth.lerp(u, -34.0F, -24.0F) + Mth.sin(localT * 0.5F) * 4.0F;
            case 2 -> Mth.lerp(u, -24.0F, -32.0F);
            // Positive yaw swings the LEFT (-X) side (Copper Valve, Fluid Pipes, Casting Table & Cooler) cleanly into foreground!
            case 3 -> Mth.lerp(u, -16.0F, 52.0F);
            case 4 -> Mth.lerp(u, 52.0F, 44.0F);
            default -> 44.0F - (localT / STEP_DURATION_SEC) * 84.0F; // Smooth showcase orbit sweeping left-side -> front!
        };
    }

    private float computeStepBasePitch(int step, float localT) {
        float u = easeInOut(Mth.clamp(localT / 1.1F, 0.0F, 1.0F));
        return switch (step) {
            case 0 -> 28.0F;
            case 1 -> Mth.lerp(u, 28.0F, 26.0F);
            case 2 -> Mth.lerp(u, 26.0F, 36.0F); // Looks gently down onto top Material/Flux Ports & Tank!
            case 3 -> Mth.lerp(u, 36.0F, 25.0F);
            case 4 -> 24.0F;
            default -> 26.0F;
        };
    }

    private void renderTopHeader(GuiGraphics g, int step) {
        // Left title badge
        g.fill(14, 10, 17, 31, COL_AMBER);
        g.drawString(this.font, Component.translatable("ponder.knights_edge.furnace.title"), 22, 11, COL_TEXT_HI, true);
        Component sub = Component.translatable("ponder.knights_edge.furnace.subtitle",
                step + 1, STEP_COUNT, furnaceHeight, furnaceTotalCapacity(furnaceHeight));
        g.drawString(this.font, sub, 22, 22, COL_TEXT_MUTED, false);

        // Top-right Height Selector pills (H2 / H3 / H4)
        for (ButtonBox b : buttons) {
            if (!b.id().startsWith("h")) continue;
            int bg = b.active() ? 0xFF8C5314 : 0xFF28201A;
            int border = b.active() ? COL_AMBER : COL_BRONZE_DIM;
            int fg = b.active() ? COL_TEXT_HI : COL_TEXT_BODY;
            g.fill(b.x(), b.y(), b.x() + b.w(), b.y() + b.h(), border);
            g.fill(b.x() + 1, b.y() + 1, b.x() + b.w() - 1, b.y() + b.h() - 1, bg);
            int tw = this.font.width(b.label());
            g.drawString(this.font, b.label(), b.x() + (b.w() - tw) / 2, b.y() + 5, fg, b.active());
        }
    }

    private void renderProjectedCallout(GuiGraphics g, Matrix4f sceneMat, int step, float localT) {
        float fade = easeOut(Mth.clamp(localT / 0.35F, 0.0F, 1.0F));
        if (fade < 0.05F) return;

        // Focus 3D world coordinate + showcase icon + accent color for each step
        float fx, fy, fz;
        ItemStack icon;
        int accent;
        String titleKey = "ponder.knights_edge.step." + (step + 1) + ".title";
        String bodyKey  = "ponder.knights_edge.step." + (step + 1) + ".body";
        switch (step) {
            case 0 -> { fx = 0.9F; fy = 0.55F; fz = 0.5F; icon = new ItemStack(CastingRegistry.FUEL_PORT.get()); accent = COL_AMBER; }
            case 1 -> { fx = 0.5F; fy = furnaceHeight * 0.55F; fz = -0.5F; icon = new ItemStack(Blocks.DEEPSLATE_BRICKS); accent = COL_AMBER; }
            case 2 -> { fx = 0.8F; fy = furnaceHeight - 0.35F; fz = 0.2F; icon = new ItemStack(CastingRegistry.MODULES.get(CastingAssemblyLayout.Role.MATERIAL).get()); accent = COL_CYAN; }
            case 3 -> { fx = -1.5F; fy = 0.85F; fz = -1.2F; icon = new ItemStack(CastingRegistry.VALVE.get()); accent = COL_AMBER; }
            case 4 -> { fx = -1.5F; fy = 0.55F; fz = -0.5F; icon = new ItemStack(CastingRegistry.TABLE.get()); accent = COL_JADE; }
            default -> { fx = 0.5F; fy = 0.70F; fz = 0.5F; icon = new ItemStack(CastingRegistry.HAMMER.get()); accent = COL_CRIMSON; }
        }

        // Exact 3D -> 2D GUI projection!
        Vector4f v = new Vector4f(fx, fy, fz, 1.0F);
        sceneMat.transform(v);
        int tx = Mth.clamp(Math.round(v.x), 30, this.width - 30);
        int ty = Mth.clamp(Math.round(v.y), 52, this.height - 62);

        // Place callout card cleanly on the left side (never obscuring center furnace!)
        int cardW = Math.min(206, Math.max(154, Math.round(this.width * 0.34F)));
        Component title = Component.translatable(titleKey);
        Component body = (step == 1)
                ? Component.translatable(bodyKey, furnaceHeight, furnaceTotalCapacity(furnaceHeight))
                : (step == 2 && furnaceHeight == 2)
                ? Component.translatable("ponder.knights_edge.step.3.body_h2")
                : Component.translatable(bodyKey);
        List<FormattedCharSequence> lines = this.font.split(body, cardW - 14);
        int cardH = 26 + lines.size() * 10 + 6;
        int cardX = 16;
        int cardY = Mth.clamp(ty - cardH / 2, 48, this.height - 54 - cardH);

        // Draw Create-Ponder glowing anchor dot + orthogonal leader line from card edge -> 3D block target!
        int lineStartX = cardX + cardW;
        int lineStartY = cardY + 14;
        int midX = (lineStartX + tx) / 2;
        int lineCol = (Math.round(fade * 215) << 24) | (accent & 0x00FFFFFF);
        if (tx > lineStartX + 8) {
            g.fill(lineStartX, lineStartY, midX, lineStartY + 1, lineCol);
            g.fill(midX, Math.min(lineStartY, ty), midX + 1, Math.max(lineStartY, ty) + 1, lineCol);
            g.fill(midX, ty, tx, ty + 1, lineCol);
        }
        // Pulsing 3D focus reticle dot on the target block
        g.fill(tx - 3, ty - 3, tx + 4, ty + 4, 0xCC110F0E);
        g.fill(tx - 2, ty - 2, tx + 3, ty + 3, lineCol);

        // Draw Callout Card (dark Ponder parchment-slate with accent spine + real item icon)
        g.fill(cardX + 3, cardY + 3, cardX + cardW + 3, cardY + cardH + 3, 0x66000000);
        g.fill(cardX, cardY, cardX + cardW, cardY + cardH, COL_PANEL_EDGE);
        g.fill(cardX + 1, cardY + 1, cardX + cardW - 1, cardY + cardH - 1, COL_PANEL_BG);
        g.fill(cardX + 1, cardY + 1, cardX + 4, cardY + cardH - 1, accent);

        if (!icon.isEmpty()) {
            g.renderItem(icon, cardX + 8, cardY + 5);
        }
        g.drawString(this.font, title, cardX + 27, cardY + 9, COL_TEXT_HI, true);
        g.fill(cardX + 7, cardY + 23, cardX + cardW - 7, cardY + 24, 0x55C59343);

        int cy = cardY + 28;
        for (FormattedCharSequence line : lines) {
            g.drawString(this.font, line, cardX + 8, cy, COL_TEXT_BODY, false);
            cy += 10;
        }
    }

    private void renderBottomHud(GuiGraphics g, int mouseX, int mouseY, int activeStep) {
        // Control buttons
        for (ButtonBox b : buttons) {
            if (b.id().startsWith("h")) continue;
            boolean hov = b.contains(mouseX, mouseY);
            int bg = hov ? 0xFF6B3A18 : (b.active() ? 0xFF472E16 : 0xFF241D18);
            int border = hov ? COL_AMBER : COL_PANEL_EDGE;
            g.fill(b.x(), b.y(), b.x() + b.w(), b.y() + b.h(), border);
            g.fill(b.x() + 1, b.y() + 1, b.x() + b.w() - 1, b.y() + b.h() - 1, bg);
            int tw = this.font.width(b.label());
            g.drawString(this.font, b.label(), b.x() + (b.w() - tw) / 2, b.y() + 6, COL_TEXT_HI, true);
        }

        // Create-Ponder Segmented Progress Bar (6 clickable step segments!)
        int gap = 3;
        int segW = (barW - gap * (STEP_COUNT - 1)) / STEP_COUNT;
        for (int i = 0; i < STEP_COUNT; i++) {
            int sx = barX + i * (segW + gap);
            boolean hov = mouseX >= sx && mouseX < sx + segW && mouseY >= barY - 4 && mouseY < barY + barH + 4;
            g.fill(sx, barY, sx + segW, barY + barH, hov ? COL_AMBER : COL_BRONZE_DIM);
            g.fill(sx + 1, barY + 1, sx + segW - 1, barY + barH - 1, 0xFF1A1511);

            float fillRatio = 0.0F;
            if (i < activeStep) fillRatio = 1.0F;
            else if (i == activeStep) fillRatio = Mth.clamp(stepLocalTime() / STEP_DURATION_SEC, 0.0F, 1.0F);
            int fw = Math.round((segW - 2) * fillRatio);
            if (fw > 0) {
                g.fill(sx + 1, barY + 1, sx + 1 + fw, barY + barH - 1, (i == activeStep) ? COL_AMBER : 0xFF9C6924);
            }
        }

        // Bottom subtle controls hint
        Component hint = Component.translatable("ponder.knights_edge.controls_hint");
        int hw = this.font.width(hint);
        g.drawString(this.font, hint, barX + (barW - hw) / 2, this.height - 12, COL_TEXT_MUTED, false);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            for (ButtonBox b : buttons) {
                if (b.contains(mouseX, mouseY)) {
                    handleButton(b.id());
                    return true;
                }
            }
            // Click any segment on the Ponder timeline bar to jump straight to that step!
            if (mouseX >= barX && mouseX <= barX + barW && mouseY >= barY - 5 && mouseY <= barY + barH + 5) {
                float ratio = (float) ((mouseX - barX) / Math.max(1.0D, barW));
                timelineSec = Mth.clamp(ratio * TOTAL_DURATION_SEC, 0.0F, TOTAL_DURATION_SEC - 0.02F);
                playClickSound();
                return true;
            }
            dragging = true;
            lastDragX = mouseX;
            lastDragY = mouseY;
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (dragging && button == 0) {
            userYawOffset += (float) (mouseX - lastDragX) * 0.65F;
            userPitchOffset = Mth.clamp(userPitchOffset + (float) (mouseY - lastDragY) * 0.45F, -24.0F, 36.0F);
            lastDragX = mouseX;
            lastDragY = mouseY;
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == 0 && dragging) {
            dragging = false;
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        camZoom = Mth.clamp(camZoom + (float) delta * 0.10F, 0.68F, 1.65F);
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_SPACE) {
            playing = !playing;
            playClickSound();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_LEFT || keyCode == GLFW.GLFW_KEY_A) {
            jumpStep(-1);
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_RIGHT || keyCode == GLFW.GLFW_KEY_D) {
            jumpStep(+1);
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_R) {
            timelineSec = 0.0F;
            userYawOffset = 0.0F;
            userPitchOffset = 0.0F;
            camZoom = 1.0F;
            playing = true;
            playClickSound();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private void handleButton(String id) {
        playClickSound();
        switch (id) {
            case "prev" -> jumpStep(-1);
            case "next" -> jumpStep(+1);
            case "play" -> playing = !playing;
            case "replay" -> {
                timelineSec = 0.0F;
                userYawOffset = 0.0F;
                userPitchOffset = 0.0F;
                playing = true;
            }
            case "back" -> onClose();
            case "h2" -> setFurnaceHeight(2);
            case "h3" -> setFurnaceHeight(3);
            case "h4" -> setFurnaceHeight(4);
            default -> {}
        }
    }

    private void jumpStep(int delta) {
        int next = Math.floorMod(currentStep() + delta, STEP_COUNT);
        timelineSec = next * STEP_DURATION_SEC + 0.01F;
    }

    public static int furnaceTotalCapacity(int h) {
        return switch (h) {
            case 2 -> 200;
            case 3 -> 400;
            default -> 600;
        };
    }

    private static float easeOut(float x) {
        float inv = 1.0F - Mth.clamp(x, 0.0F, 1.0F);
        return 1.0F - inv * inv * inv;
    }

    private static float easeInOut(float x) {
        float t = Mth.clamp(x, 0.0F, 1.0F);
        return t < 0.5F ? 4.0F * t * t * t : 1.0F - (float) Math.pow(-2.0F * t + 2.0F, 3.0D) / 2.0F;
    }

    private static void playClickSound() {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
    }
}
