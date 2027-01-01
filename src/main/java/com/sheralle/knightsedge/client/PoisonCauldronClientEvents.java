package com.sheralle.knightsedge.client;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LayeredCauldronBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.slf4j.Logger;

import java.util.Set;

public final class PoisonCauldronClientEvents {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final float TINT_RED = 0.45F;
    private static final float TINT_GREEN = 0.95F;
    private static final float TINT_BLUE = 0.55F;
    private static final float TINT_ALPHA = 0.56F;
    private static final double INSET = 0.235D;
    private static final double SURFACE_OFFSET = 0.018D;
    private static final int DEBUG_LOG_INTERVAL_TICKS = 100;
    private static int lastTrackedCount = -1;
    private static int lastRenderedCount = -1;
    private static int lastSkippedUnloaded = -1;
    private static int lastSkippedInvalidBlock = -1;
    private static long lastDebugGameTime = Long.MIN_VALUE;

    @SubscribeEvent
    public void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            return;
        }

        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) {
            return;
        }

        Set<Long> poisonCauldrons = PoisonCauldronClientState.getPositions(level);
        if (poisonCauldrons.isEmpty()) {
            return;
        }

        Camera camera = event.getCamera();
        PoseStack poseStack = event.getPoseStack();
        double camX = camera.getPosition().x;
        double camY = camera.getPosition().y;
        double camZ = camera.getPosition().z;

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);

        BufferBuilder bufferBuilder = null;
        int renderedCount = 0;
        int skippedUnloaded = 0;
        int skippedInvalidBlock = 0;
        String sampleDetails = null;

        for (Long positionKey : poisonCauldrons) {
            BlockPos blockPos = BlockPos.of(positionKey);
            if (!level.isLoaded(blockPos)) {
                skippedUnloaded++;
                continue;
            }

            BlockState blockState = level.getBlockState(blockPos);
            if (!blockState.is(Blocks.WATER_CAULDRON)) {
                skippedInvalidBlock++;
                continue;
            }

            if (bufferBuilder == null) {
                bufferBuilder = new BufferBuilder(256);
                bufferBuilder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            }

            double fluidSurfaceY = blockPos.getY() + getSurfaceHeight(blockState) + SURFACE_OFFSET;
            double minX = blockPos.getX() + INSET - camX;
            double maxX = blockPos.getX() + 1.0D - INSET - camX;
            double minZ = blockPos.getZ() + INSET - camZ;
            double maxZ = blockPos.getZ() + 1.0D - INSET - camZ;
            double topY = fluidSurfaceY - camY;

            addTopQuad(bufferBuilder, poseStack, minX, maxX, minZ, maxZ, topY);
            renderedCount++;

            if (sampleDetails == null) {
                sampleDetails = String.format(
                        "pos=%s | blockState=%s | cauldronLevel=%d | quadMin=(%.3f, %.3f, %.3f) | quadMax=(%.3f, %.3f, %.3f) | yHeight=%.3f | colorRGBA=(%.2f, %.2f, %.2f, %.2f) | camera=(%.3f, %.3f, %.3f)",
                        blockPos,
                        blockState.getBlock().builtInRegistryHolder().key().location(),
                        blockState.getValue(LayeredCauldronBlock.LEVEL),
                        minX,
                        topY,
                        minZ,
                        maxX,
                        topY,
                        maxZ,
                        topY,
                        TINT_RED,
                        TINT_GREEN,
                        TINT_BLUE,
                        TINT_ALPHA,
                        camX,
                        camY,
                        camZ
                );
                sampleDetails = sampleDetails + " | depthTest=enabled";
            }
        }

        if (bufferBuilder != null) {
            BufferUploader.drawWithShader(bufferBuilder.end());
        }

        logRenderState(level, poisonCauldrons.size(), renderedCount, skippedUnloaded, skippedInvalidBlock, sampleDetails);

        RenderSystem.enableCull();
        RenderSystem.depthMask(true);
        RenderSystem.disableBlend();
    }

    @SubscribeEvent
    public void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        PoisonCauldronClientState.clearAll();
        lastTrackedCount = -1;
        lastRenderedCount = -1;
        lastSkippedUnloaded = -1;
        lastSkippedInvalidBlock = -1;
    }

    private static double getSurfaceHeight(BlockState blockState) {
        int level = blockState.getValue(LayeredCauldronBlock.LEVEL);
        return switch (level) {
            case 1 -> 0.375D;
            case 2 -> 0.5625D;
            default -> 0.75D;
        };
    }

    private static void addTopQuad(BufferBuilder bufferBuilder, PoseStack poseStack, double minX, double maxX, double minZ, double maxZ, double topY) {
        bufferBuilder.vertex(poseStack.last().pose(), (float) minX, (float) topY, (float) minZ)
                .color(TINT_RED, TINT_GREEN, TINT_BLUE, TINT_ALPHA)
                .endVertex();
        bufferBuilder.vertex(poseStack.last().pose(), (float) minX, (float) topY, (float) maxZ)
                .color(TINT_RED, TINT_GREEN, TINT_BLUE, TINT_ALPHA)
                .endVertex();
        bufferBuilder.vertex(poseStack.last().pose(), (float) maxX, (float) topY, (float) maxZ)
                .color(TINT_RED, TINT_GREEN, TINT_BLUE, TINT_ALPHA)
                .endVertex();
        bufferBuilder.vertex(poseStack.last().pose(), (float) maxX, (float) topY, (float) minZ)
                .color(TINT_RED, TINT_GREEN, TINT_BLUE, TINT_ALPHA)
                .endVertex();
    }

    private static void logRenderState(
            ClientLevel level,
            int trackedCount,
            int renderedCount,
            int skippedUnloaded,
            int skippedInvalidBlock,
            String sampleDetails
    ) {
        boolean stateChanged = trackedCount != lastTrackedCount
                || renderedCount != lastRenderedCount
                || skippedUnloaded != lastSkippedUnloaded
                || skippedInvalidBlock != lastSkippedInvalidBlock;
        boolean throttleElapsed = level.getGameTime() - lastDebugGameTime >= DEBUG_LOG_INTERVAL_TICKS;

        if (!stateChanged && !throttleElapsed) {
            return;
        }

        lastTrackedCount = trackedCount;
        lastRenderedCount = renderedCount;
        lastSkippedUnloaded = skippedUnloaded;
        lastSkippedInvalidBlock = skippedInvalidBlock;
        lastDebugGameTime = level.getGameTime();
        int attemptedCount = Math.max(0, trackedCount - skippedUnloaded - skippedInvalidBlock);
        int visibleQuadsCount = renderedCount;
        LOGGER.info(
                "Poison cauldron render state | renderStage={} | dimension={} | clientCachePositionsCount={} | renderAttemptedCount={} | renderedVisibleQuadsCount={} | skippedUnloaded={} | skippedInvalidBlock={} | sample={}",
                RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS,
                level.dimension().location(),
                trackedCount,
                attemptedCount,
                visibleQuadsCount,
                skippedUnloaded,
                skippedInvalidBlock,
                sampleDetails == null ? "none" : sampleDetails
        );
    }
}
