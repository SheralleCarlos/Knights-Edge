package com.sheralle.knightsedge.client.casting;

import com.sheralle.knightsedge.casting.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

public final class CastingScreen extends AbstractContainerScreen<CastingMenu> {
    private Button selector, hammer, burn;
    public CastingScreen(CastingMenu menu, Inventory inventory, Component title) { super(menu, inventory, title); imageWidth = 176; imageHeight = 198; inventoryLabelY = 101; }
    protected void init() {
        super.init();
        if (menu.machine.kind == CastingRegistry.Kind.BENCH) {
            selector = addRenderableWidget(Button.builder(Component.translatable("casting.knights_edge.type"), b -> action(1)).bounds(leftPos + 60, topPos + 20, 48, 18).build());
            hammer = addRenderableWidget(Button.builder(Component.translatable("casting.knights_edge.hammer"), b -> action(2)).bounds(leftPos + 111, topPos + 20, 57, 18).build());
        } else if (menu.machine.kind == CastingRegistry.Kind.FURNACE) burn = addRenderableWidget(Button.builder(Component.translatable("casting.knights_edge.burn"), b -> action(3)).bounds(leftPos + 8, topPos + 20, 73, 18).build());
    }
    private void action(int action) { CastingNetwork.CHANNEL.sendToServer(new CastingNetwork.Action(menu.containerId, menu.machine.getBlockPos(), action, menu.machine.revision)); }
    protected void containerTick() {
        super.containerTick();
        if (selector != null) { selector.active = menu.machine.hits == 0; hammer.active = menu.machine.status != 5; }
    }
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics); super.render(graphics, mouseX, mouseY, partialTick); renderTooltip(graphics, mouseX, mouseY);
        if (menu.machine.kind == CastingRegistry.Kind.FURNACE && mouseX >= leftPos + 97 && mouseX <= leftPos + 170 && mouseY >= topPos + 16 && mouseY <= topPos + 65) graphics.renderTooltip(font, Component.translatable("casting.knights_edge.thresholds"), mouseX, mouseY);
        for (int i = 0; i <= menu.machineSlots; i++) {
            var slot = menu.slots.get(i);
            if (mouseX >= leftPos + slot.x && mouseX < leftPos + slot.x + 16 && mouseY >= topPos + slot.y && mouseY < topPos + slot.y + 16 && slot.getItem().isEmpty()) graphics.renderTooltip(font, Component.translatable("casting.knights_edge.slot_help." + slotKey(i)), mouseX, mouseY);
        }
        if (burn != null && burn.isHoveredOrFocused()) graphics.renderTooltip(font, Component.translatable("casting.knights_edge.direct_help"), mouseX, mouseY);
    }
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        g.fill(leftPos, topPos, leftPos + imageWidth, topPos + imageHeight, 0xff242d29);
        g.fill(leftPos + 2, topPos + 2, leftPos + imageWidth - 2, topPos + imageHeight - 2, 0xffded8c4);
        for (var slot : menu.slots) { int x = leftPos + slot.x, y = topPos + slot.y; g.fill(x - 1, y - 1, x + 17, y + 17, 0xff33463c); g.fill(x, y, x + 16, y + 16, 0xffb0ae99); }
        CastingMachineEntity m = menu.machine;
        if (m.kind == CastingRegistry.Kind.BENCH) {
            CastingRecipe recipe = m.benchRecipe();
            if (recipe != null) {
                ItemStack[] inputs = recipe.ingredient.getItems(); if (inputs.length > 0) g.renderItem(inputs[0], leftPos + 12, topPos + 44);
                g.renderItem(recipe.output(), leftPos + 91, topPos + 44);
                int[] outline = recipe.outline;
                for (int i = 0; i + 3 < outline.length; i += 2) line(g, leftPos + 42 + outline[i], topPos + 39 + outline[i + 1] / 2, leftPos + 42 + outline[i + 2], topPos + 39 + outline[i + 3] / 2, 0xff344c42);
                g.drawString(font, Component.translatable("casting.knights_edge.hits", m.hits), leftPos + 117, topPos + 47, 0xff24332d, false);
                if (m.mode == 1) g.drawString(font, recipe.moldType.getPath(), leftPos + 34, topPos + 57, 0xff24332d, false);
            }
        } else if (m.kind == CastingRegistry.Kind.FURNACE) {
            fan(g, leftPos + 133, topPos + 44, m.temperature);
            g.drawString(font, m.temperature + " C", leftPos + 109, topPos + 48, 0xff24332d, false);
            g.drawString(font, m.fuel + " mB " + (m.enabled ? "ON" : "OFF"), leftPos + 8, topPos + 43, 0xff24332d, false);
            g.drawString(font, m.progress + "/100  " + m.amount + " mB", leftPos + 8, topPos + 56, 0xff24332d, false);
        } else {
            g.drawString(font, Component.translatable("casting.knights_edge.cool", m.progress, m.amount), leftPos + 8, topPos + 24, 0xff24332d, false);
            ItemStack mold = m.getItem(0); if (CastingMoldItem.type(mold) != null) {
                String type = CastingMoldItem.type(mold).getPath(); g.drawString(font, type, leftPos + 8, topPos + 43, 0xff24332d, false);
            }
        }
        g.drawString(font, Component.translatable(m.kind == CastingRegistry.Kind.FURNACE && m.footprintReason != 0 ? "casting.knights_edge.footprint." + m.footprintReason : "casting.knights_edge.status." + m.status), leftPos + 8, topPos + 92, 0xff24332d, false);
    }
    protected void renderLabels(GuiGraphics g, int x, int y) {
        g.drawString(font, title, titleLabelX, titleLabelY, 0xff24332d, false); g.drawString(font, playerInventoryTitle, inventoryLabelX, inventoryLabelY, 0xff24332d, false);
        for (int i = 0; i <= menu.machineSlots; i++) {
            var slot = menu.slots.get(i); Component label = Component.translatable("casting.knights_edge.slot." + slotKey(i));
            g.pose().pushPose(); g.pose().translate(slot.x + 8, 85, 0); g.pose().scale(.7F, .7F, 1);
            g.drawString(font, label, -font.width(label) / 2, 0, 0xff24332d, false); g.pose().popPose();
        }
    }
    private String slotKey(int slot) {
        if (slot == menu.machineSlots) return "preview";
        return switch (menu.machine.kind) {
            case FURNACE -> switch (slot) { case 0 -> "material"; case 1 -> "flux"; case 2 -> "fuel"; default -> "bucket"; };
            case BENCH -> switch (slot) { case 0 -> "input"; case 1 -> "hammer"; default -> "output"; };
            case TABLE -> slot == 0 ? "mold" : "output";
        };
    }
    private static void fan(GuiGraphics g, int cx, int cy, int temperature) {
        for (int x = -22; x <= 22; x++) for (int y = -22; y <= 0; y++) {
            double angle = Math.toDegrees(Math.atan2(x, -y));
            if (x * x + y * y <= 484 && Math.abs(angle) <= 60) { double t = (angle + 60) / 120; int red = (int)(255 * Math.min(1, 2 * t)), green = (int)(220 * Math.min(1, 2 * (1 - t))); g.fill(cx + x, cy + y, cx + x + 1, cy + y + 1, 0xff000000 | red << 16 | green << 8 | 0x20); }
        }
        // Screen coordinates have downward +Y, so negate world +Z pointer angle.
        double angle = Math.toRadians(60 - 120 * (Math.max(20, Math.min(1600, temperature)) - 20) / 1580.0);
        line(g, cx, cy, cx - (int)(Math.sin(angle) * 21), cy - (int)(Math.cos(angle) * 21), 0xff202821);
    }
    private static void line(GuiGraphics g, int x0, int y0, int x1, int y1, int color) {
        int dx = Math.abs(x1 - x0), sx = x0 < x1 ? 1 : -1, dy = -Math.abs(y1 - y0), sy = y0 < y1 ? 1 : -1, error = dx + dy;
        while (true) { g.fill(x0, y0, x0 + 1, y0 + 1, color); if (x0 == x1 && y0 == y1) break; int twice = 2 * error; if (twice >= dy) { error += dy; x0 += sx; } if (twice <= dx) { error += dx; y0 += sy; } }
    }
}
