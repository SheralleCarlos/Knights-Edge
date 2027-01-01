package com.sheralle.knightsedge.client;

import com.sheralle.knightsedge.KnightsEdge;
import com.sheralle.knightsedge.casting.AlloyReinforcement;
import com.sheralle.knightsedge.casting.CastingRegistry;
import com.sheralle.knightsedge.registry.ModEnchantments;
import com.sheralle.knightsedge.registry.ModItems;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraftforge.registries.ForgeRegistries;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/**
 * Self-contained double-page illustrated martial treatise ("骑士之锋·兵典").
 * Organized by 6 gameplay sections:
 *   1. 总纲 (Core & Kinetics)   2. 步战 (Infantry Combat)    3. 骑空 (Cavalry & Aerial)
 *   4. 淬附 (Venom & Builds)    5. 锻铸 (Forging & Alloy)    6. 制胜 (Victory Tactics & Trials)
 */
public final class KnightsHandbookScreen extends Screen {
    private static final int BOOK_W = 356;
    private static final int BOOK_H = 212;
    private static final int TAB_H = 18;
    private static final int TAB_W = 55;
    private static final int TAB_GAP = 3;
    private static final int PAGE_W = 152;
    private static final int CHAPTER_COUNT = 6;
    private static final int[] SPREADS_PER_CHAPTER = {2, 2, 2, 2, 3, 2};
    private static final int TOTAL_SPREADS = 13;

    // Warm medieval parchment + oxblood leather + Zhou bronze palette
    private static final int COL_LEATHER_OUTER = 0xFF2B1012;
    private static final int COL_LEATHER_MAIN  = 0xFF561D21;
    private static final int COL_LEATHER_HI    = 0xFF72292E;
    private static final int COL_BRONZE_DARK   = 0xFF755220;
    private static final int COL_BRONZE_MID    = 0xFFB5863C;
    private static final int COL_BRONZE_HI     = 0xFFE2BE6E;
    private static final int COL_PAGE_EDGE     = 0xFFCDB991;
    private static final int COL_PAGE_BG       = 0xFFF3E7CC;
    private static final int COL_PAGE_SHADE    = 0xFFE7D7B4;
    private static final int COL_CARD_BG       = 0xFFE9DAB6;
    private static final int COL_CARD_BORDER   = 0xFFB89B6B;
    private static final int COL_INK_DARK      = 0xFF2B1C12;
    private static final int COL_INK_BODY      = 0xFF433022;
    private static final int COL_INK_MUTED     = 0xFF6E5843;
    private static final int COL_CRIMSON       = 0xFF832024;
    private static final int COL_JADE          = 0xFF295F4E;
    private static final int COL_STEEL         = 0xFF2D4B66;
    private static final int COL_AMBER         = 0xFF8C5314;

    private static final int[] TAB_COLORS = {
            0xFF842428, // 1. 总纲 Core      - Oxblood Crimson
            0xFF2E4D6B, // 2. 步战 Infantry  - Forged Steel
            0xFF7A5D1F, // 3. 骑空 Cavalry   - Cavalry Ochre
            0xFF3E6327, // 4. 淬附 Builds    - Alchemical Moss
            0xFF8F551E, // 5. 锻铸 Forge     - Molten Bronze
            0xFF2B604F  // 6. 制胜 Mastery   - Zhou Patina Jade
    };

    private static final String[] TAB_KEYS = {
            "handbook.knights_edge.zone.core",
            "handbook.knights_edge.zone.infantry",
            "handbook.knights_edge.zone.cavalry",
            "handbook.knights_edge.zone.builds",
            "handbook.knights_edge.zone.forge",
            "handbook.knights_edge.zone.mastery"
    };

    private int chapter;
    private int spread;
    private int bookX;
    private int bookY;

    private final List<ItemHitbox> itemHitboxes = new ArrayList<>();
    private final List<TabHitbox> tabHitboxes = new ArrayList<>();
    private final List<ActionHitbox> actionHitboxes = new ArrayList<>();
    private int prevBtnX, prevBtnY, nextBtnX, nextBtnY;
    private static final int NAV_W = 54;
    private static final int NAV_H = 14;

    private int ponderPreviewHeight = 3;
    private int ponderCachedHeight = -1;
    private List<FurnacePonderScreen.BlockEntry> ponderPreviewBlocks;
    private final long ponderStartNs = System.nanoTime();

    private ItemStack[] tabIcons;

    public KnightsHandbookScreen(int initialChapter, int initialSpread) {
        super(Component.translatable("item.knights_edge.knights_handbook"));
        this.chapter = Math.max(0, Math.min(CHAPTER_COUNT - 1, initialChapter));
        this.spread = Math.max(0, Math.min(SPREADS_PER_CHAPTER[this.chapter] - 1, initialSpread));
    }

    @Override
    protected void init() {
        super.init();
        int totalH = BOOK_H + TAB_H - 3;
        this.bookX = (this.width - BOOK_W) / 2;
        this.bookY = Math.max(TAB_H + 2, (this.height - totalH) / 2 + TAB_H - 3);
        this.prevBtnX = bookX + 16;
        this.prevBtnY = bookY + BOOK_H - 22;
        this.nextBtnX = bookX + BOOK_W - 16 - NAV_W;
        this.nextBtnY = bookY + BOOK_H - 22;
        initTabIcons();
        rebuildTabHitboxes();
    }

    private void initTabIcons() {
        if (tabIcons != null) return;
        ItemStack masteryGe = new ItemStack(ModItems.NETHERITE_GE.get());
        masteryGe.getOrCreateTag().putBoolean(AlloyReinforcement.FLAG, true);
        tabIcons = new ItemStack[]{
                new ItemStack(ModItems.KNIGHTS_HANDBOOK.get()),
                new ItemStack(Items.SHIELD),
                new ItemStack(Items.SADDLE),
                lookupModItem("poison_cauldron", Items.CAULDRON),
                itemStack(CastingRegistry.HAMMER.get()),
                masteryGe
        };
    }

    private void rebuildTabHitboxes() {
        tabHitboxes.clear();
        int totalTabsW = CHAPTER_COUNT * TAB_W + (CHAPTER_COUNT - 1) * TAB_GAP;
        int startX = bookX + (BOOK_W - totalTabsW) / 2;
        int baseY = bookY - TAB_H + 3;
        for (int i = 0; i < CHAPTER_COUNT; i++) {
            tabHitboxes.add(new TabHitbox(i, startX + i * (TAB_W + TAB_GAP), baseY, TAB_W, TAB_H));
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        KnightsHandbookClient.remember(chapter, spread);
        super.onClose();
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(g);
        itemHitboxes.clear();
        actionHitboxes.clear();

        for (TabHitbox tab : tabHitboxes) {
            if (tab.index != chapter) {
                renderTab(g, tab, false, tab.contains(mouseX, mouseY));
            }
        }
        renderBookShell(g);
        renderTab(g, tabHitboxes.get(chapter), true, tabHitboxes.get(chapter).contains(mouseX, mouseY));

        int leftX = bookX + 16;
        int rightX = bookX + 188;
        int topY = bookY + 13;
        renderSpreadContent(g, leftX, rightX, topY, mouseX, mouseY);
        renderNavigation(g, mouseX, mouseY);

        for (ItemHitbox box : itemHitboxes) {
            if (box.contains(mouseX, mouseY) && !box.stack.isEmpty()) {
                g.renderTooltip(this.font, box.stack, mouseX, mouseY);
                break;
            }
        }
    }

    private void renderBookShell(GuiGraphics g) {
        int x = bookX, y = bookY, w = BOOK_W, h = BOOK_H;
        g.fill(x + 5, y + 6, x + w + 5, y + h + 6, 0x66000000);
        g.fill(x, y, x + w, y + h, COL_LEATHER_OUTER);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, COL_LEATHER_MAIN);
        g.fill(x + 2, y + 2, x + w - 2, y + 3, COL_LEATHER_HI);
        g.fill(x + 2, y + 2, x + 3, y + h - 2, COL_LEATHER_HI);

        drawCornerBracket(g, x + 1, y + 1, true, true);
        drawCornerBracket(g, x + w - 1, y + 1, false, true);
        drawCornerBracket(g, x + 1, y + h - 1, true, false);
        drawCornerBracket(g, x + w - 1, y + h - 1, false, false);

        g.fill(x + 6, y + 6, x + w - 6, y + h - 5, COL_BRONZE_DARK);
        g.fill(x + 7, y + 6, x + w - 7, y + h - 6, COL_PAGE_EDGE);
        g.fill(x + 9, y + 7, x + w - 9, y + h - 8, COL_PAGE_SHADE);
        g.fill(x + 10, y + 8, x + w - 10, y + h - 9, COL_PAGE_BG);

        int mid = x + w / 2;
        drawRectOutline(g, x + 12, y + 10, mid - 7, y + h - 11, 0x44A07D46);
        drawRectOutline(g, mid + 7, y + 10, x + w - 12, y + h - 11, 0x44A07D46);

        for (int dx = -10; dx <= 10; dx++) {
            float t = 1.0F - Math.abs(dx) / 11.0F;
            int alpha = Math.round(t * t * 92.0F);
            g.fill(mid + dx, y + 7, mid + dx + 1, y + h - 8, (alpha << 24) | 0x2B190C);
        }
        g.fill(mid, y + 8, mid + 1, y + h - 9, 0x664A2E18);
        g.fill(mid - 6, y + 1, mid + 6, y + 6, COL_BRONZE_MID);
        g.fill(mid - 5, y + 2, mid + 5, y + 4, COL_BRONZE_HI);
        g.fill(mid - 6, y + h - 6, mid + 6, y + h - 1, COL_BRONZE_DARK);
        g.fill(mid - 5, y + h - 5, mid + 5, y + h - 3, COL_BRONZE_MID);
    }

    private void drawCornerBracket(GuiGraphics g, int cx, int cy, boolean left, boolean top) {
        int sx = left ? 1 : -1;
        int sy = top ? 1 : -1;
        int x0 = left ? cx : cx - 12;
        int x1 = left ? cx + 12 : cx;
        int y0 = top ? cy : cy - 12;
        int y1 = top ? cy + 12 : cy;
        g.fill(x0, top ? cy : cy - 3, x1, top ? cy + 3 : cy, COL_BRONZE_MID);
        g.fill(left ? cx : cx - 3, y0, left ? cx + 3 : cx, y1, COL_BRONZE_MID);
        g.fill(cx + sx, cy + sy, cx + sx * 4, cy + sy * 2, COL_BRONZE_HI);
        g.fill(cx + sx, cy + sy, cx + sx * 2, cy + sy * 4, COL_BRONZE_HI);
    }

    private void renderTab(GuiGraphics g, TabHitbox tab, boolean active, boolean hovered) {
        int yOff = active ? -2 : (hovered ? -1 : 1);
        int x0 = tab.x, y0 = tab.y + yOff, x1 = tab.x + tab.w, y1 = bookY + (active ? 6 : 2);
        int silk = TAB_COLORS[tab.index];
        int silkHi = brighten(silk, hovered || active ? 24 : 8);

        g.fill(x0, y0, x1, y1, COL_LEATHER_OUTER);
        g.fill(x0 + 1, y0 + 1, x1 - 1, y1, active ? silkHi : silk);
        g.fill(x0 + 1, y0 + 1, x1 - 1, y0 + 2, active ? COL_BRONZE_HI : COL_BRONZE_MID);

        ItemStack icon = tabIcons[tab.index];
        if (!icon.isEmpty()) {
            g.pose().pushPose();
            g.pose().translate(x0 + 4.0F, y0 + 3.5F, 0.0F);
            g.pose().scale(0.65F, 0.65F, 1.0F);
            g.renderItem(icon, 0, 0);
            g.pose().popPose();
        }
        g.drawString(this.font, tr(TAB_KEYS[tab.index]), x0 + 17, y0 + 5, active ? 0xFFFFF4DC : 0xFFE5D7BC, true);
    }

    private void renderNavigation(GuiGraphics g, int mouseX, int mouseY) {
        int globalPage = globalSpreadIndex();
        boolean canPrev = globalPage > 0;
        boolean canNext = globalPage < TOTAL_SPREADS - 1;

        drawNavButton(g, prevBtnX, prevBtnY, tr("handbook.knights_edge.nav.prev"),
                canPrev, canPrev && inRect(mouseX, mouseY, prevBtnX, prevBtnY, NAV_W, NAV_H));
        drawNavButton(g, nextBtnX, nextBtnY, tr("handbook.knights_edge.nav.next"),
                canNext, canNext && inRect(mouseX, mouseY, nextBtnX, nextBtnY, NAV_W, NAV_H));

        Component chFooter = Component.translatable("handbook.knights_edge.footer.zone",
                tr(TAB_KEYS[chapter]), spread + 1, SPREADS_PER_CHAPTER[chapter]);
        int cfW = this.font.width(chFooter);
        g.drawString(this.font, chFooter, bookX + 16 + (PAGE_W - cfW) / 2 + 24, bookY + BOOK_H - 19, COL_INK_MUTED, false);

        Component keyHint = tr("handbook.knights_edge.footer.hint");
        int khW = this.font.width(keyHint);
        g.drawString(this.font, keyHint, bookX + 188 + Math.max(0, (PAGE_W - NAV_W - khW) / 2), bookY + BOOK_H - 19, COL_INK_MUTED, false);
    }

    private void drawNavButton(GuiGraphics g, int x, int y, Component text, boolean enabled, boolean hovered) {
        int bg = !enabled ? 0xFFD9C9A5 : (hovered ? 0xFF7B262A : 0xFF5D2124);
        int border = !enabled ? 0xFFB39E74 : (hovered ? COL_BRONZE_HI : COL_BRONZE_MID);
        int fg = !enabled ? 0xFF9C8868 : 0xFFFFF2D6;
        g.fill(x, y, x + NAV_W, y + NAV_H, border);
        g.fill(x + 1, y + 1, x + NAV_W - 1, y + NAV_H - 1, bg);
        int tw = this.font.width(text);
        g.drawString(this.font, text, x + (NAV_W - tw) / 2, y + 3, fg, enabled);
    }

    private void renderSpreadContent(GuiGraphics g, int lx, int rx, int ty, int mouseX, int mouseY) {
        switch (chapter) {
            case 0 -> { if (spread == 0) renderZoneCore1(g, lx, rx, ty); else renderZoneCore2(g, lx, rx, ty); }
            case 1 -> { if (spread == 0) renderZoneInfantry1(g, lx, rx, ty); else renderZoneInfantry2(g, lx, rx, ty); }
            case 2 -> { if (spread == 0) renderZoneCavalry1(g, lx, rx, ty); else renderZoneCavalry2(g, lx, rx, ty); }
            case 3 -> { if (spread == 0) renderZoneBuilds1(g, lx, rx, ty); else renderZoneBuilds2(g, lx, rx, ty); }
            case 4 -> {
                if (spread == 0) renderZoneForge1(g, lx, rx, ty, mouseX, mouseY);
                else if (spread == 1) renderZoneForgePonder(g, lx, rx, ty, mouseX, mouseY);
                else renderZoneForge2(g, lx, rx, ty);
            }
            default -> { if (spread == 0) renderZoneMastery1(g, lx, rx, ty); else renderZoneMastery2(g, lx, rx, ty); }
        }
    }

    // ==================== ZONE 1: 总纲 (CORE & KINETICS) ====================
    private void renderZoneCore1(GuiGraphics g, int lx, int rx, int ty) {
        int y = drawPageHeader(g, lx, ty, "handbook.knights_edge.z1.s1.l_title", COL_CRIMSON);
        y = drawItemShowcaseBar(g, lx, y, List.of(
                new ItemStack(ModItems.IRON_SPEAR.get()),
                new ItemStack(ModItems.KNIGHTS_HANDBOOK.get()),
                new ItemStack(ModItems.IRON_GE.get())
        ));
        y = drawParagraph(g, lx, y + 3, "handbook.knights_edge.z1.s1.l_p1");
        y = drawInfoCard(g, lx, y + 3, "handbook.knights_edge.z1.s1.l_card_t",
                "handbook.knights_edge.z1.s1.l_card_b", COL_CRIMSON);
        drawPillRow(g, lx, y + 4, List.of(
                new Pill("handbook.knights_edge.pill.reach6", COL_STEEL),
                new Pill("handbook.knights_edge.pill.weight10", COL_AMBER)
        ));

        int ry = drawPageHeader(g, rx, ty, "handbook.knights_edge.z1.s1.r_title", COL_CRIMSON);
        ry = drawParagraph(g, rx, ry + 1, "handbook.knights_edge.z1.s1.r_p1");
        ry = drawKineticGauge(g, rx, ry + 4);
        ry = drawInfoCard(g, rx, ry + 5, "handbook.knights_edge.z1.s1.r_card_t",
                "handbook.knights_edge.z1.s1.r_card_b", COL_AMBER);
        drawParagraphMuted(g, rx, ry + 3, "handbook.knights_edge.z1.s1.r_tip");
    }

    private void renderZoneCore2(GuiGraphics g, int lx, int rx, int ty) {
        int y = drawPageHeader(g, lx, ty, "handbook.knights_edge.z1.s2.l_title", COL_CRIMSON);
        g.fill(lx, y, lx + PAGE_W, y + 12, 0xFFE2CFA5);
        g.drawString(this.font, tr("handbook.knights_edge.tbl.tier"), lx + 2, y + 2, COL_INK_DARK, false);
        g.drawString(this.font, tr("handbook.knights_edge.tbl.dmg"), lx + 54, y + 2, COL_INK_DARK, false);
        g.drawString(this.font, tr("handbook.knights_edge.tbl.dur"), lx + 96, y + 2, COL_INK_DARK, false);
        g.drawString(this.font, tr("handbook.knights_edge.tbl.tox"), lx + 128, y + 2, COL_INK_DARK, false);
        y += 14;

        ItemStack[] spears = {
                new ItemStack(ModItems.WOODEN_SPEAR.get()), new ItemStack(ModItems.STONE_SPEAR.get()),
                new ItemStack(ModItems.IRON_SPEAR.get()), new ItemStack(ModItems.DIAMOND_SPEAR.get()),
                new ItemStack(ModItems.NETHERITE_SPEAR.get())
        };
        ItemStack[] ges = {
                new ItemStack(ModItems.WOODEN_GE.get()), new ItemStack(ModItems.STONE_GE.get()),
                new ItemStack(ModItems.IRON_GE.get()), new ItemStack(ModItems.DIAMOND_GE.get()),
                new ItemStack(ModItems.NETHERITE_GE.get())
        };
        String[] dmgCols = {"3.2/3.5", "4.0/4.4", "4.8/5.3", "5.6/6.2", "6.4/7.0"};
        String[] durCols = {"280", "485", "745", "1715", "2235"};
        String[] toxCols = {"128", "64", "32", "24", "24"};
        for (int i = 0; i < 5; i++) {
            g.fill(lx, y, lx + PAGE_W, y + 20, (i % 2 == 0) ? 0xFFF7EED9 : 0xFFEBDCB9);
            drawSlot(g, lx + 2, y + 2, spears[i]);
            drawSlot(g, lx + 21, y + 2, ges[i]);
            g.drawString(this.font, dmgCols[i], lx + 43, y + 6, COL_CRIMSON, false);
            g.drawString(this.font, durCols[i], lx + 94, y + 6, COL_INK_BODY, false);
            g.drawString(this.font, toxCols[i], lx + 129, y + 6, COL_JADE, false);
            y += 21;
        }
        drawParagraphMuted(g, lx, y + 3, "handbook.knights_edge.z1.s2.l_note");

        int ry = drawPageHeader(g, rx, ty, "handbook.knights_edge.z1.s2.r_title", COL_CRIMSON);
        ry = drawKeyRow(g, rx, ry, "handbook.knights_edge.key.lmb", "handbook.knights_edge.z1.s2.k1");
        ry = drawKeyRow(g, rx, ry, "handbook.knights_edge.key.rmb_hold", "handbook.knights_edge.z1.s2.k2");
        ry = drawKeyRow(g, rx, ry, "handbook.knights_edge.key.rlmb", "handbook.knights_edge.z1.s2.k3");
        ry = drawKeyRow(g, rx, ry, "handbook.knights_edge.key.shield_lmb", "handbook.knights_edge.z1.s2.k4");
        ry = drawKeyRow(g, rx, ry, "handbook.knights_edge.key.lmb_hold", "handbook.knights_edge.z1.s2.k5");
        ry = drawKeyRow(g, rx, ry, "handbook.knights_edge.key.ge_rmb", "handbook.knights_edge.z1.s2.k6");
        drawParagraphMuted(g, rx, ry + 3, "handbook.knights_edge.z1.s2.r_repair");
    }

    // ==================== ZONE 2: 步战 (INFANTRY COMBAT — SPEAR & GE TOGETHER!) ====================
    private void renderZoneInfantry1(GuiGraphics g, int lx, int rx, int ty) {
        int y = drawPageHeader(g, lx, ty, "handbook.knights_edge.z2.s1.l_title", COL_STEEL);
        y = drawItemShowcaseBar(g, lx, y, List.of(
                new ItemStack(ModItems.IRON_SPEAR.get()),
                new ItemStack(ModItems.DIAMOND_SPEAR.get()),
                new ItemStack(ModItems.IRON_GE.get()),
                new ItemStack(ModItems.DIAMOND_GE.get())
        ));
        y = drawMoveCard(g, lx, y + 3, "handbook.knights_edge.key.lmb",
                "handbook.knights_edge.z2.s1.m1_t", "handbook.knights_edge.z2.s1.m1_b", COL_STEEL);
        drawMoveCard(g, lx, y + 3, "handbook.knights_edge.key.lmb",
                "handbook.knights_edge.z2.s1.m2_t", "handbook.knights_edge.z2.s1.m2_b", COL_JADE);

        int ry = drawPageHeader(g, rx, ty, "handbook.knights_edge.z2.s1.r_title", COL_JADE);
        ry = drawMoveCard(g, rx, ry + 1, "handbook.knights_edge.key.ge_rmb",
                "handbook.knights_edge.z2.s1.m3_t", "handbook.knights_edge.z2.s1.m3_b", COL_CRIMSON);
        ry = drawPillRow(g, rx, ry + 3, List.of(
                new Pill("handbook.knights_edge.pill.ge_heavy", COL_CRIMSON),
                new Pill("handbook.knights_edge.pill.ge_no_pull", COL_JADE)
        ));
        drawInfoCard(g, rx, ry + 4, "handbook.knights_edge.z2.s1.r_card_t",
                "handbook.knights_edge.z2.s1.r_card_b", COL_JADE);
    }

    private void renderZoneInfantry2(GuiGraphics g, int lx, int rx, int ty) {
        int y = drawPageHeader(g, lx, ty, "handbook.knights_edge.z2.s2.l_title", COL_STEEL);
        y = drawItemShowcaseBar(g, lx, y, List.of(
                new ItemStack(Items.SHIELD),
                new ItemStack(ModItems.IRON_SPEAR.get()),
                enchantedBook(ModEnchantments.BALANCE.get(), 4)
        ));
        y = drawMoveCard(g, lx, y + 3, "handbook.knights_edge.key.rmb_hold",
                "handbook.knights_edge.z2.s2.m1_t", "handbook.knights_edge.z2.s2.m1_b", COL_STEEL);
        drawMoveCard(g, lx, y + 3, "handbook.knights_edge.key.shield_lmb",
                "handbook.knights_edge.z2.s2.m2_t", "handbook.knights_edge.z2.s2.m2_b", COL_CRIMSON);

        int ry = drawPageHeader(g, rx, ty, "handbook.knights_edge.z2.s2.r_title", COL_STEEL);
        ry = drawMoveCard(g, rx, ry + 1, "handbook.knights_edge.key.rlmb",
                "handbook.knights_edge.z2.s2.m3_t", "handbook.knights_edge.z2.s2.m3_b", COL_CRIMSON);
        ry = drawPillRow(g, rx, ry + 3, List.of(
                new Pill("handbook.knights_edge.pill.flurry_hits", COL_STEEL),
                new Pill("handbook.knights_edge.pill.shield_break", COL_CRIMSON)
        ));
        drawMoveCard(g, rx, ry + 4, "handbook.knights_edge.key.lmb_hold",
                "handbook.knights_edge.z2.s2.m4_t", "handbook.knights_edge.z2.s2.m4_b", COL_AMBER);
    }

    // ==================== ZONE 3: 骑空 (CAVALRY & AERIAL WARFARE) ====================
    private void renderZoneCavalry1(GuiGraphics g, int lx, int rx, int ty) {
        int y = drawPageHeader(g, lx, ty, "handbook.knights_edge.z3.s1.l_title", COL_AMBER);
        y = drawItemShowcaseBar(g, lx, y, List.of(
                new ItemStack(Items.SADDLE),
                new ItemStack(ModItems.DIAMOND_SPEAR.get()),
                enchantedBook(ModEnchantments.BALANCE.get(), 4)
        ));
        y = drawMoveCard(g, lx, y + 3, "handbook.knights_edge.key.lmb",
                "handbook.knights_edge.z3.s1.m1_t", "handbook.knights_edge.z3.s1.m1_b", COL_STEEL);
        drawMoveCard(g, lx, y + 3, "handbook.knights_edge.key.rmb_tap",
                "handbook.knights_edge.z3.s1.m2_t", "handbook.knights_edge.z3.s1.m2_b", COL_CRIMSON);

        int ry = drawPageHeader(g, rx, ty, "handbook.knights_edge.z3.s1.r_title", COL_AMBER);
        ry = drawItemShowcaseBar(g, rx, ry, List.of(
                new ItemStack(Items.SADDLE),
                new ItemStack(ModItems.NETHERITE_GE.get()),
                enchantedBook(ModEnchantments.RIDING_SURGE.get(), 3)
        ));
        ry = drawMoveCard(g, rx, ry + 3, "handbook.knights_edge.key.lmb",
                "handbook.knights_edge.z3.s1.m3_t", "handbook.knights_edge.z3.s1.m3_b", COL_JADE);
        drawMoveCard(g, rx, ry + 3, "handbook.knights_edge.key.rmb_tap",
                "handbook.knights_edge.z3.s1.m4_t", "handbook.knights_edge.z3.s1.m4_b", COL_AMBER);
    }

    private void renderZoneCavalry2(GuiGraphics g, int lx, int rx, int ty) {
        int y = drawPageHeader(g, lx, ty, "handbook.knights_edge.z3.s2.l_title", COL_AMBER);
        y = drawItemShowcaseBar(g, lx, y, List.of(
                new ItemStack(Items.ELYTRA),
                new ItemStack(ModItems.NETHERITE_SPEAR.get())
        ));
        y = drawMoveCard(g, lx, y + 3, "handbook.knights_edge.key.rmb_hold",
                "handbook.knights_edge.z3.s2.m1_t", "handbook.knights_edge.z3.s2.m1_b", COL_STEEL);
        drawInfoCard(g, lx, y + 4, "handbook.knights_edge.z3.s2.l_card_t",
                "handbook.knights_edge.z3.s2.l_card_b", COL_CRIMSON);

        int ry = drawPageHeader(g, rx, ty, "handbook.knights_edge.z3.s2.r_title", COL_AMBER);
        ry = drawItemShowcaseBar(g, rx, ry, List.of(
                new ItemStack(Items.ELYTRA),
                new ItemStack(ModItems.NETHERITE_GE.get()),
                enchantedBook(ModEnchantments.RIDING_SURGE.get(), 3)
        ));
        ry = drawMoveCard(g, rx, ry + 3, "handbook.knights_edge.key.lmb",
                "handbook.knights_edge.z3.s2.m2_t", "handbook.knights_edge.z3.s2.m2_b", COL_JADE);
        drawMoveCard(g, rx, ry + 3, "handbook.knights_edge.key.rmb_tap",
                "handbook.knights_edge.z3.s2.m3_t", "handbook.knights_edge.z3.s2.m3_b", COL_AMBER);
    }

    // ==================== ZONE 4: 淬附 (VENOM, 9 ENCHANTMENTS & WINNING BUILDS) ====================
    private void renderZoneBuilds1(GuiGraphics g, int lx, int rx, int ty) {
        int y = drawPageHeader(g, lx, ty, "handbook.knights_edge.z4.s1.l_title", COL_JADE);
        y = drawItemShowcaseBar(g, lx, y, List.of(
                new ItemStack(Items.CAULDRON),
                new ItemStack(Items.FERMENTED_SPIDER_EYE),
                lookupModItem("poison_cauldron", Items.CAULDRON),
                enchantedBook(ModEnchantments.VENOMOUS.get(), 2)
        ));
        y = drawStepCard(g, lx, y + 3, "1", "handbook.knights_edge.z4.s1.step1", COL_JADE);
        y = drawStepCard(g, lx, y + 2, "2", "handbook.knights_edge.z4.s1.step2", COL_JADE);
        y = drawStepCard(g, lx, y + 2, "3", "handbook.knights_edge.z4.s1.step3", COL_JADE);
        drawParagraphMuted(g, lx, y + 3, "handbook.knights_edge.z4.s1.l_note");

        int ry = drawPageHeader(g, rx, ty, "handbook.knights_edge.z4.s1.r_title", COL_JADE);
        ry = drawEnchantRow(g, rx, ry, ModEnchantments.STANCE.get(), 2, "handbook.knights_edge.enc.stance");
        ry = drawEnchantRow(g, rx, ry, ModEnchantments.RIDING_SURGE.get(), 3, "handbook.knights_edge.enc.riding_surge");
        ry = drawEnchantRow(g, rx, ry, ModEnchantments.WAR_SPIRIT.get(), 3, "handbook.knights_edge.enc.war_spirit");
        ry = drawEnchantRow(g, rx, ry, ModEnchantments.DOUBLE_EDGED.get(), 1, "handbook.knights_edge.enc.double_edged");
        drawEnchantRow(g, rx, ry, ModEnchantments.BALANCE.get(), 4, "handbook.knights_edge.enc.balance");
    }

    private void renderZoneBuilds2(GuiGraphics g, int lx, int rx, int ty) {
        int y = drawPageHeader(g, lx, ty, "handbook.knights_edge.z4.s2.l_title", COL_JADE);
        y = drawEnchantRow(g, lx, y, ModEnchantments.VENOMOUS.get(), 2, "handbook.knights_edge.enc.venomous");
        y = drawEnchantRow(g, lx, y, ModEnchantments.LIGHTWEIGHT.get(), 1, "handbook.knights_edge.enc.lightweight");
        y = drawEnchantRow(g, lx, y, ModEnchantments.UNDEAD_REPAIR.get(), 4, "handbook.knights_edge.enc.undead_repair");
        y = drawEnchantRow(g, lx, y, ModEnchantments.FAYU.get(), 1, "handbook.knights_edge.enc.fayu");
        drawParagraphMuted(g, lx, y + 2, "handbook.knights_edge.z4.s2.l_note");

        int ry = drawPageHeader(g, rx, ty, "handbook.knights_edge.z4.s2.r_title", COL_CRIMSON);
        ry = drawInfoCard(g, rx, ry + 1, "handbook.knights_edge.z4.s2.b1_t",
                "handbook.knights_edge.z4.s2.b1_b", COL_STEEL);
        ry = drawInfoCard(g, rx, ry + 3, "handbook.knights_edge.z4.s2.b2_t",
                "handbook.knights_edge.z4.s2.b2_b", COL_AMBER);
        drawInfoCard(g, rx, ry + 3, "handbook.knights_edge.z4.s2.b3_t",
                "handbook.knights_edge.z4.s2.b3_b", COL_JADE);
    }

    // ==================== ZONE 5: 锻铸 (FORGING, 3D PONDER, FURNACES & ALLOY) ====================
    private void renderZoneForge1(GuiGraphics g, int lx, int rx, int ty, int mouseX, int mouseY) {
        int y = drawPageHeader(g, lx, ty, "handbook.knights_edge.z5.s1.l_title", COL_AMBER);
        ItemStack spearMold = new ItemStack(CastingRegistry.MOLD.get());
        spearMold.getOrCreateTag().putString("MoldType", "knights_edge:spearhead");
        ItemStack geMold = new ItemStack(CastingRegistry.MOLD.get());
        geMold.getOrCreateTag().putString("MoldType", "knights_edge:gehead");
        y = drawItemShowcaseBar(g, lx, y, List.of(
                itemStack(CastingRegistry.BENCH.get()),
                itemStack(CastingRegistry.HAMMER.get()),
                spearMold, geMold
        ));
        y = drawStepCard(g, lx, y + 3, "1", "handbook.knights_edge.z5.s1.step1", COL_AMBER);
        y = drawStepCard(g, lx, y + 2, "2", "handbook.knights_edge.z5.s1.step2", COL_AMBER);
        y = drawStepCard(g, lx, y + 2, "3", "handbook.knights_edge.z5.s1.step3", COL_AMBER);
        drawStepCard(g, lx, y + 2, "4", "handbook.knights_edge.z5.s1.step4", COL_AMBER);

        int ry = drawPageHeader(g, rx, ty, "handbook.knights_edge.z5.s1.r_title", COL_AMBER);
        ry = drawItemShowcaseBar(g, rx, ry, List.of(
                itemStack(CastingRegistry.FUEL_PORT.get()),
                lookupModItem("casting_material_port", Items.DEEPSLATE_BRICKS),
                lookupModItem("casting_flux_port", Items.HOPPER),
                lookupModItem("casting_bellows", Items.LEATHER),
                itemStack(CastingRegistry.TANK.get())
        ));
        ry = drawParagraph(g, rx, ry + 3, "handbook.knights_edge.z5.s1.r_p1");
        ry = drawFurnaceTiers(g, rx, ry + 3);
        drawActionButton(g, rx, ry + 4, PAGE_W, 17, "ponder_open",
                tr("handbook.knights_edge.fg.ponder_btn"), COL_AMBER, mouseX, mouseY);
    }

    private void renderZoneForgePonder(GuiGraphics g, int lx, int rx, int ty, int mouseX, int mouseY) {
        int y = drawPageHeader(g, lx, ty, "handbook.knights_edge.fg.ponder.l_title", COL_AMBER);

        int vpX = lx, vpY = y + 1, vpW = PAGE_W, vpH = 98;
        g.fill(vpX, vpY, vpX + vpW, vpY + vpH, COL_BRONZE_DARK);
        g.fill(vpX + 1, vpY + 1, vpX + vpW - 1, vpY + vpH - 1, 0xFF1A1512);
        g.fillGradient(vpX + 1, vpY + 1, vpX + vpW - 1, vpY + vpH - 1, 0xFF14110F, 0xFF241C16);

        if (ponderPreviewBlocks == null || ponderCachedHeight != ponderPreviewHeight) {
            ponderPreviewBlocks = FurnacePonderScreen.buildBlueprint(ponderPreviewHeight);
            ponderCachedHeight = ponderPreviewHeight;
        }
        float elapsedSec = (System.nanoTime() - ponderStartNs) / 1.0E9F;
        float previewYaw = -36.0F + elapsedSec * 18.0F;

        g.flush();
        g.enableScissor(vpX + 1, vpY + 1, vpX + vpW - 1, vpY + vpH - 1);
        FurnacePonderScreen.render3DScene(g, vpX + vpW * 0.52F, vpY + vpH * 0.57F, 13.8F,
                previewYaw, 26.0F, ponderPreviewBlocks, ponderPreviewHeight,
                FurnacePonderScreen.STEP_COUNT - 1, 3.0F, elapsedSec, false);
        g.disableScissor();

        g.pose().pushPose();
        g.pose().translate(0.0F, 0.0F, 440.0F);
        Component tag = Component.translatable("ponder.knights_edge.preview_badge",
                ponderPreviewHeight, FurnacePonderScreen.furnaceTotalCapacity(ponderPreviewHeight));
        int tw = this.font.width(tag);
        g.fill(vpX + 4, vpY + 4, vpX + tw + 10, vpY + 15, 0xCC1E1712);
        g.drawString(this.font, tag, vpX + 7, vpY + 6, 0xFFE8B458, false);
        g.pose().popPose();

        int pillY = vpY + vpH + 4;
        int pillW = (PAGE_W - 8) / 3;
        for (int h = 2; h <= 4; h++) {
            int px = lx + (h - 2) * (pillW + 4);
            boolean sel = (ponderPreviewHeight == h);
            drawActionButton(g, px, pillY, pillW, 14, "ponder_h" + h,
                    Component.translatable("ponder.knights_edge.height_tag", h),
                    sel ? COL_AMBER : COL_BRONZE_DARK, mouseX, mouseY);
        }

        drawActionButton(g, lx, pillY + 18, PAGE_W, 18, "ponder_open",
                tr("handbook.knights_edge.fg.ponder_btn_full"), COL_CRIMSON, mouseX, mouseY);

        int ry = drawPageHeader(g, rx, ty, "handbook.knights_edge.fg.ponder.r_title", COL_AMBER) - 2;
        int[] stepAccents = {COL_AMBER, COL_AMBER, COL_STEEL, COL_AMBER, COL_JADE, COL_CRIMSON};
        int maxTextW = PAGE_W - 21;
        for (int s = 0; s < FurnacePonderScreen.STEP_COUNT; s++) {
            int rowH = 21;
            boolean hov = inRect(mouseX, mouseY, rx, ry, PAGE_W, rowH);
            g.fill(rx, ry, rx + PAGE_W, ry + rowH, hov ? 0xFFF2E2BE : COL_CARD_BG);
            drawRectOutline(g, rx, ry, rx + PAGE_W, ry + rowH, hov ? COL_AMBER : COL_CARD_BORDER);
            g.fill(rx + 3, ry + 5, rx + 14, ry + 16, stepAccents[s]);
            g.drawString(this.font, String.valueOf(s + 1), rx + 6, ry + 7, 0xFFFFF4DC, false);

            String titleStr = this.font.plainSubstrByWidth(
                    tr("ponder.knights_edge.step." + (s + 1) + ".title").getString(), maxTextW);
            String shortStr = this.font.plainSubstrByWidth(
                    tr("handbook.knights_edge.fg.ponder.step" + (s + 1) + "_short").getString(), maxTextW);
            g.drawString(this.font, titleStr, rx + 18, ry + 2, COL_INK_DARK, false);
            g.drawString(this.font, shortStr, rx + 18, ry + 11, COL_INK_MUTED, false);
            actionHitboxes.add(new ActionHitbox("ponder_step_" + s, rx, ry, PAGE_W, rowH));
            ry += rowH + 2;
        }
        drawParagraphMuted(g, rx, ry + 1, "handbook.knights_edge.fg.ponder.r_hint");
    }

    private void drawActionButton(GuiGraphics g, int x, int y, int w, int h, String actionId,
                                  Component label, int accent, int mouseX, int mouseY) {
        boolean hov = inRect(mouseX, mouseY, x, y, w, h);
        int fill = hov ? brighten(accent, 22) : accent;
        int border = hov ? COL_BRONZE_HI : COL_BRONZE_MID;
        g.fill(x, y, x + w, y + h, border);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, fill);
        int tw = this.font.width(label);
        g.drawString(this.font, label, x + (w - tw) / 2, y + (h - 8) / 2, 0xFFFFF5DF, true);
        actionHitboxes.add(new ActionHitbox(actionId, x, y, w, h));
    }

    private void renderZoneForge2(GuiGraphics g, int lx, int rx, int ty) {
        int y = drawPageHeader(g, lx, ty, "handbook.knights_edge.z5.s2.l_title", COL_AMBER);
        y = drawMeltLadder(g, lx, y + 1);
        y = drawItemShowcaseBar(g, lx, y + 4, List.of(
                itemStack(CastingRegistry.VALVE.get()),
                itemStack(CastingRegistry.PIPE.get()),
                itemStack(CastingRegistry.TABLE.get()),
                itemStack(CastingRegistry.COOLER.get())
        ));
        drawParagraph(g, lx, y + 3, "handbook.knights_edge.z5.s2.l_p2");

        int ry = drawPageHeader(g, rx, ty, "handbook.knights_edge.z5.s2.r_title", COL_AMBER);
        ItemStack alloySpear = new ItemStack(ModItems.NETHERITE_SPEAR.get());
        alloySpear.getOrCreateTag().putBoolean(AlloyReinforcement.FLAG, true);
        ItemStack alloyGe = new ItemStack(ModItems.NETHERITE_GE.get());
        alloyGe.getOrCreateTag().putBoolean(AlloyReinforcement.FLAG, true);
        ItemStack alloyMold = new ItemStack(CastingRegistry.MOLD.get());
        alloyMold.getOrCreateTag().putString("MoldType", "knights_edge:spearhead");
        alloyMold.getOrCreateTag().putBoolean(AlloyReinforcement.FLAG, true);
        ry = drawItemShowcaseBar(g, rx, ry, List.of(alloyMold, alloySpear, alloyGe));
        ry = drawParagraph(g, rx, ry + 3, "handbook.knights_edge.z5.s2.r_p1");
        ry = drawPillRow(g, rx, ry + 3, List.of(
                new Pill("handbook.knights_edge.pill.alloy_dmg", COL_CRIMSON),
                new Pill("handbook.knights_edge.pill.alloy_dur", COL_AMBER)
        ));
        drawInfoCard(g, rx, ry + 5, "handbook.knights_edge.z5.s2.r_card_t",
                "handbook.knights_edge.z5.s2.r_card_b", COL_AMBER);
    }

    // ==================== ZONE 6: 制胜 (COMBAT MASTERY & TRIALS) ====================
    private void renderZoneMastery1(GuiGraphics g, int lx, int rx, int ty) {
        int y = drawPageHeader(g, lx, ty, "handbook.knights_edge.z6.s1.l_title", COL_JADE);
        y = drawStepCard(g, lx, y + 1, "1", "handbook.knights_edge.z6.s1.rule1", COL_CRIMSON);
        y = drawStepCard(g, lx, y + 3, "2", "handbook.knights_edge.z6.s1.rule2", COL_STEEL);
        y = drawStepCard(g, lx, y + 3, "3", "handbook.knights_edge.z6.s1.rule3", COL_JADE);
        drawStepCard(g, lx, y + 3, "4", "handbook.knights_edge.z6.s1.rule4", COL_AMBER);

        int ry = drawPageHeader(g, rx, ty, "handbook.knights_edge.z6.s1.r_title", COL_JADE);
        ry = drawInfoCard(g, rx, ry + 1, "handbook.knights_edge.z6.s1.t1_t",
                "handbook.knights_edge.z6.s1.t1_b", COL_CRIMSON);
        ry = drawInfoCard(g, rx, ry + 3, "handbook.knights_edge.z6.s1.t2_t",
                "handbook.knights_edge.z6.s1.t2_b", COL_STEEL);
        drawInfoCard(g, rx, ry + 3, "handbook.knights_edge.z6.s1.t3_t",
                "handbook.knights_edge.z6.s1.t3_b", COL_JADE);
    }

    private void renderZoneMastery2(GuiGraphics g, int lx, int rx, int ty) {
        int y = drawPageHeader(g, lx, ty, "handbook.knights_edge.z6.s2.l_title", COL_JADE);
        y = drawItemShowcaseBar(g, lx, y, List.of(
                new ItemStack(ModItems.KE_ADVANCEMENT_EMBLEM.get()),
                new ItemStack(ModItems.BREAKING_BAD_ALCHEMIST_EMBLEM.get()),
                new ItemStack(ModItems.VENOM_TEMPERING_EMBLEM.get()),
                new ItemStack(ModItems.BIOWEAPON_ADVANCEMENT_EMBLEM.get())
        ));
        y = drawParagraph(g, lx, y + 3, "handbook.knights_edge.z6.s2.l_p1");
        drawInfoCard(g, lx, y + 4, "handbook.knights_edge.z6.s2.l_card_t",
                "handbook.knights_edge.z6.s2.l_card_b", COL_JADE);

        int ry = drawPageHeader(g, rx, ty, "handbook.knights_edge.z6.s2.r_title", COL_CRIMSON);
        ry = drawInfoCard(g, rx, ry + 2, "handbook.knights_edge.z6.s2.craft_t",
                "handbook.knights_edge.z6.s2.craft_b", COL_BRONZE_DARK);
        ry = drawItemShowcaseBar(g, rx, ry + 4, List.of(
                new ItemStack(Items.BOOK),
                new ItemStack(Items.IRON_NUGGET),
                new ItemStack(Items.STICK),
                new ItemStack(ModItems.KNIGHTS_HANDBOOK.get())
        ));
        drawParagraphMuted(g, rx, ry + 5, "handbook.knights_edge.z6.s2.r_tip");
    }

    // ==================== REUSABLE VISUAL WIDGETS ====================
    private int drawPageHeader(GuiGraphics g, int x, int y, String titleKey, int accent) {
        g.fill(x, y, x + 3, y + 11, accent);
        g.drawString(this.font, tr(titleKey), x + 6, y + 2, accent, false);
        g.fill(x, y + 13, x + PAGE_W, y + 14, COL_BRONZE_MID);
        g.fill(x, y + 14, x + 38, y + 15, accent);
        return y + 18;
    }

    private int drawItemShowcaseBar(GuiGraphics g, int x, int y, List<ItemStack> stacks) {
        int barH = 22;
        g.fill(x, y, x + PAGE_W, y + barH, COL_CARD_BG);
        drawRectOutline(g, x, y, x + PAGE_W, y + barH, COL_CARD_BORDER);
        int n = stacks.size();
        int slotW = 18;
        int gap = Math.min(10, Math.max(4, (PAGE_W - n * slotW - 8) / Math.max(1, n)));
        int totalW = n * slotW + (n - 1) * gap;
        int sx = x + (PAGE_W - totalW) / 2;
        for (int i = 0; i < n; i++) {
            drawSlot(g, sx + i * (slotW + gap), y + 2, stacks.get(i));
        }
        return y + barH;
    }

    private void drawSlot(GuiGraphics g, int x, int y, ItemStack stack) {
        g.fill(x, y, x + 18, y + 18, 0xFFB0986C);
        g.fill(x + 1, y + 1, x + 17, y + 17, 0xFFE3D3AD);
        if (!stack.isEmpty()) {
            g.renderItem(stack, x + 1, y + 1);
            g.renderItemDecorations(this.font, stack, x + 1, y + 1);
            itemHitboxes.add(new ItemHitbox(x + 1, y + 1, 16, 16, stack));
        }
    }

    private int drawParagraph(GuiGraphics g, int x, int y, String key) {
        List<FormattedCharSequence> lines = this.font.split(tr(key), PAGE_W);
        for (FormattedCharSequence line : lines) {
            g.drawString(this.font, line, x, y, COL_INK_BODY, false);
            y += 10;
        }
        return y;
    }

    private int drawParagraphMuted(GuiGraphics g, int x, int y, String key) {
        List<FormattedCharSequence> lines = this.font.split(tr(key), PAGE_W);
        for (FormattedCharSequence line : lines) {
            g.drawString(this.font, line, x, y, COL_INK_MUTED, false);
            y += 9;
        }
        return y;
    }

    private int drawInfoCard(GuiGraphics g, int x, int y, String titleKey, String bodyKey, int accent) {
        List<FormattedCharSequence> lines = this.font.split(tr(bodyKey), PAGE_W - 10);
        int h = 15 + lines.size() * 9 + 3;
        g.fill(x, y, x + PAGE_W, y + h, COL_CARD_BG);
        drawRectOutline(g, x, y, x + PAGE_W, y + h, COL_CARD_BORDER);
        g.fill(x, y, x + 3, y + h, accent);
        g.drawString(this.font, tr(titleKey), x + 6, y + 3, accent, false);
        int cy = y + 14;
        for (FormattedCharSequence line : lines) {
            g.drawString(this.font, line, x + 6, cy, COL_INK_BODY, false);
            cy += 9;
        }
        return y + h;
    }

    private int drawMoveCard(GuiGraphics g, int x, int y, String keyCapKey, String titleKey, String bodyKey, int accent) {
        Component keyCap = tr(keyCapKey);
        int kw = this.font.width(keyCap) + 8;
        List<FormattedCharSequence> lines = this.font.split(tr(bodyKey), PAGE_W - 10);
        int h = 17 + lines.size() * 9 + 3;
        g.fill(x, y, x + PAGE_W, y + h, COL_CARD_BG);
        drawRectOutline(g, x, y, x + PAGE_W, y + h, COL_CARD_BORDER);
        g.fill(x, y, x + 3, y + h, accent);
        g.fill(x + 6, y + 3, x + 6 + kw, y + 14, 0xFF33261D);
        g.fill(x + 6, y + 3, x + 6 + kw, y + 4, COL_BRONZE_MID);
        g.drawString(this.font, keyCap, x + 10, y + 5, 0xFFFFF0D0, false);
        g.drawString(this.font, tr(titleKey), x + 9 + kw, y + 5, accent, false);
        int cy = y + 17;
        for (FormattedCharSequence line : lines) {
            g.drawString(this.font, line, x + 6, cy, COL_INK_BODY, false);
            cy += 9;
        }
        return y + h;
    }

    private int drawStepCard(GuiGraphics g, int x, int y, String num, String bodyKey, int accent) {
        List<FormattedCharSequence> lines = this.font.split(tr(bodyKey), PAGE_W - 20);
        int h = Math.max(16, lines.size() * 9 + 5);
        g.fill(x, y, x + PAGE_W, y + h, COL_CARD_BG);
        drawRectOutline(g, x, y, x + PAGE_W, y + h, COL_CARD_BORDER);
        g.fill(x + 3, y + 3, x + 14, y + 13, accent);
        g.drawString(this.font, num, x + 6, y + 4, 0xFFFFF4DC, false);
        int cy = y + 3;
        for (FormattedCharSequence line : lines) {
            g.drawString(this.font, line, x + 17, cy, COL_INK_BODY, false);
            cy += 9;
        }
        return y + h;
    }

    private int drawKeyRow(GuiGraphics g, int x, int y, String keyCapKey, String descKey) {
        Component cap = tr(keyCapKey);
        int kw = Math.min(54, this.font.width(cap) + 6);
        List<FormattedCharSequence> lines = this.font.split(tr(descKey), PAGE_W - kw - 6);
        int h = Math.max(13, lines.size() * 9 + 2);
        g.fill(x, y, x + kw, y + 11, 0xFF33261D);
        g.fill(x, y, x + kw, y + 1, COL_BRONZE_MID);
        g.drawString(this.font, cap, x + 3, y + 2, 0xFFFFF0D0, false);
        int cy = y + 2;
        for (FormattedCharSequence line : lines) {
            g.drawString(this.font, line, x + kw + 4, cy, COL_INK_BODY, false);
            cy += 9;
        }
        return y + h + 1;
    }

    private int drawEnchantRow(GuiGraphics g, int x, int y, Enchantment enc, int maxLvl, String descKey) {
        ItemStack book = enchantedBook(enc, maxLvl);
        List<FormattedCharSequence> lines = this.font.split(tr(descKey), PAGE_W - 24);
        int h = Math.max(21, 10 + lines.size() * 9 + 1);
        g.fill(x, y, x + PAGE_W, y + h, COL_CARD_BG);
        drawRectOutline(g, x, y, x + PAGE_W, y + h, COL_CARD_BORDER);
        drawSlot(g, x + 2, y + 2, book);
        String plainName = enc.getFullname(maxLvl).getString();
        g.drawString(this.font, plainName, x + 22, y + 2, COL_CRIMSON, false);
        int cy = y + 11;
        for (FormattedCharSequence line : lines) {
            g.drawString(this.font, line, x + 22, cy, COL_INK_BODY, false);
            cy += 9;
        }
        return y + h + 2;
    }

    private int drawPillRow(GuiGraphics g, int x, int y, List<Pill> pills) {
        int cx = x;
        for (Pill p : pills) {
            Component c = tr(p.key);
            int pw = this.font.width(c) + 8;
            if (cx + pw > x + PAGE_W) break;
            g.fill(cx, y, cx + pw, y + 12, p.color);
            g.drawString(this.font, c, cx + 4, y + 2, 0xFFFFF5DF, false);
            cx += pw + 4;
        }
        return y + 13;
    }

    private int drawKineticGauge(GuiGraphics g, int x, int y) {
        int h = 34;
        g.fill(x, y, x + PAGE_W, y + h, COL_CARD_BG);
        drawRectOutline(g, x, y, x + PAGE_W, y + h, COL_CARD_BORDER);
        int bx = x + 6, by = y + 6, bw = PAGE_W - 12, bh = 10;
        int s1 = bw / 5, s2 = (bw * 2) / 5, s3 = (bw * 7) / 10;
        g.fill(bx, by, bx + s1, by + bh, 0xFF7A6D5D);
        g.fill(bx + s1, by, bx + s2, by + bh, 0xFF4D7B57);
        g.fill(bx + s2, by, bx + s3, by + bh, 0xFFB87E2A);
        g.fill(bx + s3, by, bx + bw, by + bh, 0xFF9C272B);
        drawRectOutline(g, bx, by, bx + bw, by + bh, 0xFF3E2918);
        g.drawString(this.font, "0.95x", bx, by + 13, COL_INK_MUTED, false);
        g.drawString(this.font, "1.0x", bx + s1 + 4, by + 13, COL_JADE, false);
        g.drawString(this.font, "1.6x", bx + s2 + 8, by + 13, COL_AMBER, false);
        g.drawString(this.font, "2.40x", bx + bw - 26, by + 13, COL_CRIMSON, false);
        return y + h;
    }

    private int drawFurnaceTiers(GuiGraphics g, int x, int y) {
        String[] keys = {
                "handbook.knights_edge.z5.tier_h2",
                "handbook.knights_edge.z5.tier_h3",
                "handbook.knights_edge.z5.tier_h4"
        };
        int[] cols = {0xFF6B5A48, 0xFF8C5314, 0xFF832024};
        for (int i = 0; i < 3; i++) {
            g.fill(x, y, x + PAGE_W, y + 14, COL_CARD_BG);
            drawRectOutline(g, x, y, x + PAGE_W, y + 14, COL_CARD_BORDER);
            g.fill(x, y, x + 22, y + 14, cols[i]);
            g.drawString(this.font, "H" + (i + 2), x + 5, y + 3, 0xFFFFF4DC, false);
            g.drawString(this.font, tr(keys[i]), x + 26, y + 3, COL_INK_DARK, false);
            y += 16;
        }
        return y;
    }

    private int drawMeltLadder(GuiGraphics g, int x, int y) {
        String[] labels = {
                "handbook.knights_edge.z5.melt_wood",
                "handbook.knights_edge.z5.melt_stone",
                "handbook.knights_edge.z5.melt_iron",
                "handbook.knights_edge.z5.melt_diamond",
                "handbook.knights_edge.z5.melt_netherite"
        };
        int[] temps = {200, 500, 900, 1200, 1500};
        int[] cols = {0xFF8A5D3B, 0xFF6E7175, 0xFFA2A8B0, 0xFF318A8E, 0xFF7E2027};
        int maxBar = PAGE_W - 88;
        for (int i = 0; i < 5; i++) {
            int barW = Math.max(10, Math.round(maxBar * (temps[i] / 1500.0F)));
            g.drawString(this.font, tr(labels[i]), x, y + 1, COL_INK_DARK, false);
            int bx = x + 52;
            g.fill(bx, y + 2, bx + maxBar, y + 9, 0xFFD9C7A1);
            g.fill(bx, y + 2, bx + barW, y + 9, cols[i]);
            drawRectOutline(g, bx, y + 2, bx + maxBar, y + 9, 0x665E4629);
            g.drawString(this.font, temps[i] + "°C", bx + maxBar + 4, y + 1, cols[i], false);
            y += 12;
        }
        return y;
    }

    // ==================== INPUT HANDLING ====================
    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            for (ActionHitbox act : actionHitboxes) {
                if (act.contains(mouseX, mouseY)) {
                    handleAction(act.id);
                    return true;
                }
            }
            for (TabHitbox tab : tabHitboxes) {
                if (tab.contains(mouseX, mouseY)) {
                    if (chapter != tab.index || spread != 0) {
                        chapter = tab.index;
                        spread = 0;
                        playFlipSound();
                    }
                    return true;
                }
            }
            if (inRect(mouseX, mouseY, prevBtnX, prevBtnY, NAV_W, NAV_H)) return turnPage(-1);
            if (inRect(mouseX, mouseY, nextBtnX, nextBtnY, NAV_W, NAV_H)) return turnPage(+1);
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private void handleAction(String actionId) {
        if ("ponder_open".equals(actionId)) {
            playFlipSound();
            Minecraft.getInstance().setScreen(new FurnacePonderScreen(this, ponderPreviewHeight));
            return;
        }
        if (actionId.startsWith("ponder_h") && actionId.length() == 9) {
            int h = actionId.charAt(8) - '0';
            if (h >= 2 && h <= 4 && h != ponderPreviewHeight) {
                ponderPreviewHeight = h;
                playFlipSound();
            }
            return;
        }
        if (actionId.startsWith("ponder_step_")) {
            try {
                int step = Integer.parseInt(actionId.substring("ponder_step_".length()));
                playFlipSound();
                FurnacePonderScreen screen = new FurnacePonderScreen(this, ponderPreviewHeight);
                screen.setStepAndPause(step, false);
                Minecraft.getInstance().setScreen(screen);
            } catch (NumberFormatException ignored) {
            }
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (delta > 0.0D) return turnPage(-1);
        if (delta < 0.0D) return turnPage(+1);
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_LEFT || keyCode == GLFW.GLFW_KEY_A) return turnPage(-1);
        if (keyCode == GLFW.GLFW_KEY_RIGHT || keyCode == GLFW.GLFW_KEY_D) return turnPage(+1);
        if (keyCode >= GLFW.GLFW_KEY_1 && keyCode <= GLFW.GLFW_KEY_6) {
            int idx = keyCode - GLFW.GLFW_KEY_1;
            if (idx < CHAPTER_COUNT) {
                chapter = idx;
                spread = 0;
                playFlipSound();
                return true;
            }
        }
        if (keyCode == GLFW.GLFW_KEY_E && this.minecraft != null && this.minecraft.options.keyInventory.matches(keyCode, scanCode)) {
            this.onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private int globalSpreadIndex() {
        int idx = 0;
        for (int c = 0; c < chapter; c++) idx += SPREADS_PER_CHAPTER[c];
        return idx + spread;
    }

    private boolean turnPage(int delta) {
        int cur = globalSpreadIndex();
        int next = Math.max(0, Math.min(TOTAL_SPREADS - 1, cur + delta));
        if (next == cur) return false;
        int rem = next;
        for (int c = 0; c < CHAPTER_COUNT; c++) {
            if (rem < SPREADS_PER_CHAPTER[c]) {
                chapter = c;
                spread = rem;
                break;
            }
            rem -= SPREADS_PER_CHAPTER[c];
        }
        playFlipSound();
        return true;
    }

    private static void playFlipSound() {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.BOOK_PAGE_TURN, 1.0F));
    }

    private static Component tr(String key) { return Component.translatable(key); }
    private static ItemStack itemStack(net.minecraft.world.level.ItemLike item) { return item == null ? ItemStack.EMPTY : new ItemStack(item); }
    private static ItemStack lookupModItem(String path, Item fallback) {
        Item found = ForgeRegistries.ITEMS.getValue(new ResourceLocation(KnightsEdge.MOD_ID, path));
        return new ItemStack(found != null && found != Items.AIR ? found : fallback);
    }
    private static ItemStack enchantedBook(Enchantment enc, int level) {
        return EnchantedBookItem.createForEnchantment(new EnchantmentInstance(enc, level));
    }
    private static void drawRectOutline(GuiGraphics g, int x0, int y0, int x1, int y1, int color) {
        g.fill(x0, y0, x1, y0 + 1, color);
        g.fill(x0, y1 - 1, x1, y1, color);
        g.fill(x0, y0, x0 + 1, y1, color);
        g.fill(x1 - 1, y0, x1, y1, color);
    }
    private static boolean inRect(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }
    private static int brighten(int argb, int delta) {
        int a = (argb >>> 24) & 0xFF;
        int r = Math.min(255, ((argb >>> 16) & 0xFF) + delta);
        int gr = Math.min(255, ((argb >>> 8) & 0xFF) + delta);
        int b = Math.min(255, (argb & 0xFF) + delta);
        return (a << 24) | (r << 16) | (gr << 8) | b;
    }

    private record Pill(String key, int color) { }
    private record ItemHitbox(int x, int y, int w, int h, ItemStack stack) {
        boolean contains(double mx, double my) { return inRect(mx, my, x, y, w, h); }
    }
    private record TabHitbox(int index, int x, int y, int w, int h) {
        boolean contains(double mx, double my) { return inRect(mx, my, x, y - 3, w, h + 6); }
    }
    private record ActionHitbox(String id, int x, int y, int w, int h) {
        boolean contains(double mx, double my) { return inRect(mx, my, x, y, w, h); }
    }
}
