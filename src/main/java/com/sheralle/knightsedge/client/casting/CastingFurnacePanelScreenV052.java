package com.sheralle.knightsedge.client.casting;

import com.sheralle.knightsedge.casting.*;
import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

public final class CastingFurnacePanelScreenV052 extends AbstractContainerScreen<CastingFurnacePanelV052> {
    private static final net.minecraft.resources.ResourceLocation CHEST=new net.minecraft.resources.ResourceLocation("minecraft","textures/gui/container/generic_54.png");
    private Button install,remove;
    public CastingFurnacePanelScreenV052(CastingFurnacePanelV052 menu,Inventory inv,Component title){super(menu,inv,title);imageWidth=176;imageHeight=185;inventoryLabelY=91;}
    protected void init(){super.init();install=addRenderableWidget(Button.builder(Component.translatable("casting.knights_edge.panel.install"),b->action(0)).bounds(leftPos+8,topPos+63,76,20).build());remove=addRenderableWidget(Button.builder(Component.translatable("casting.knights_edge.panel.remove"),b->action(1)).bounds(leftPos+92,topPos+63,76,20).build());}
    private void action(int button){if(minecraft!=null&&minecraft.gameMode!=null)minecraft.gameMode.handleInventoryButtonClick(menu.containerId,button);}
    protected void containerTick(){super.containerTick();install.active=menu.state(0)>=3&&menu.state(1)==0&&menu.state(5)==1;remove.active=menu.state(1)==1&&menu.state(5)==1;}
    public void render(GuiGraphics g,int x,int y,float partial){renderBackground(g);super.render(g,x,y,partial);renderTooltip(g,x,y);}
    private void drawGauge(GuiGraphics g,int x,int y,int fillMb,boolean solid){
        g.fill(x,y,x+3,y+18,0xFF373737);
        g.fill(x+1,y+1,x+2,y+17,0xFF8B8B8B);
        int clamped=Math.max(0,Math.min(200,fillMb));
        if(clamped>0){
            int px=Math.max(1,(int)Math.round(clamped*16.0/200.0));
            g.fill(x+1,y+17-px,x+2,y+17,solid?0xFF5D7FA3:0xFFE87B24);
        }
    }
    protected void renderBg(GuiGraphics g,float partial,int x,int y){
        g.blit(CHEST,leftPos,topPos,0,0,176,17);
        // Extend the chest's blank header row, including its original vertical edge highlights.
        g.blit(CHEST,leftPos,topPos+17,176,72,0F,10F,176,1,256,256);
        // Vanilla chest lower section exactly matches inventory slots y103/121/139 and hotbar y161.
        g.blit(CHEST,leftPos,topPos+89,0,126,176,96);
        int height=menu.state(0);
        boolean installed=menu.state(1)==1;
        boolean solid=menu.state(4)==1;
        int lowerMb=menu.state(8),upperMb=menu.state(9);
        if(height>=3){
            // Slot 0 = lower tank cell (H3 single / H4 bottom).
            g.blit(CHEST,leftPos+149,topPos+41,7,17,18,18);
            drawGauge(g,leftPos+144,topPos+41,lowerMb,solid);
        }
        if(height>=4){
            // Slot 1 = upper tank cell (H4 top).
            g.blit(CHEST,leftPos+149,topPos+21,7,17,18,18);
            drawGauge(g,leftPos+144,topPos+21,upperMb,solid);
            // Subtle link bridge showing both stacked slots form one 400 mB tank column.
            g.fill(leftPos+156,topPos+39,leftPos+160,topPos+41,installed?0xFF8B5A2B:0xFF777777);
        }
        String status=height<3?"h2":height>=4?(installed?"h4_installed":"h4_empty"):(installed?"h3_installed":"h3_empty");
        int textWidth=height>=3?130:158;
        var statusLines=font.split(Component.translatable("casting.knights_edge.panel."+status),textWidth);
        for(int i=0;i<Math.min(2,statusLines.size());i++){
            g.drawString(font,statusLines.get(i),leftPos+8,topPos+21+i*10,0x404040,false);
        }
        if(installed){
            var icon=menu.slots.get(0).getItem();
            var paid=icon.hasTag()?icon.getTag().getCompound("CastingTankPayload").getCompound("Liquid"):new CompoundTag();
            var raw=ItemStack.of(paid.getCompound("Identity").getCompound("ActualRaw"));
            Component content=raw.isEmpty()?Component.translatable("casting.knights_edge.panel.no_liquid"):raw.getHoverName();
            g.drawString(font,font.plainSubstrByWidth(Component.translatable("casting.knights_edge.panel.contents",content,menu.state(2),menu.state(3)).getString(),textWidth),leftPos+8,topPos+34,0x404040,false);
            Component phase=Component.translatable("casting.knights_edge.panel."+(solid?"solid":"liquid"));
            if(height>=4)phase=phase.copy().append(" · "+lowerMb+"/"+upperMb);
            g.drawString(font,font.plainSubstrByWidth(phase.getString(),textWidth),leftPos+8,topPos+46,0x404040,false);
        }else if(height>=3){
            g.drawString(font,Component.translatable("casting.knights_edge.panel.capacity",menu.state(3)),leftPos+8,topPos+34,0x404040,false);
            String hintKey=menu.state(7)==1?"casting.knights_edge.panel.slot_hint_ready":"casting.knights_edge.panel.slot_hint_install";
            g.drawString(font,font.plainSubstrByWidth(Component.translatable(hintKey).getString(),textWidth),leftPos+8,topPos+46,0x404040,false);
        }
    }
    protected void renderTooltip(GuiGraphics g,int x,int y){
        if(this.hoveredSlot!=null&&(this.hoveredSlot==menu.slots.get(0)||this.hoveredSlot==menu.slots.get(1))){
            int height=menu.state(0);
            boolean upper=this.hoveredSlot==menu.slots.get(1);
            if(height<3||upper&&height<4)return;
            boolean installed=menu.state(1)==1;
            int fill=upper?menu.state(9):menu.state(8);
            List<Component> tip=new ArrayList<>();
            String slotKey=height>=4?(upper?"casting.knights_edge.panel.slot_upper":"casting.knights_edge.panel.slot_lower"):"casting.knights_edge.panel.slot_single";
            tip.add(Component.translatable(slotKey).withStyle(ChatFormatting.GOLD));
            if(installed){
                tip.add(Component.translatable("casting.knights_edge.panel.slot_fill",fill).withStyle(ChatFormatting.GRAY));
                tip.add(Component.translatable("casting.knights_edge.panel."+(menu.state(4)==1?"solid":"liquid")).withStyle(menu.state(4)==1?ChatFormatting.AQUA:ChatFormatting.YELLOW));
                if(height>=4)tip.add(Component.translatable("casting.knights_edge.panel.slot_linked").withStyle(ChatFormatting.DARK_GRAY));
                tip.add(Component.translatable("casting.knights_edge.panel.slot_hint_remove").withStyle(ChatFormatting.GREEN));
            }else{
                tip.add(Component.translatable("casting.knights_edge.panel.slot_hint_install").withStyle(ChatFormatting.AQUA));
            }
            g.renderComponentTooltip(font,tip,x,y);
            return;
        }
        super.renderTooltip(g,x,y);
    }
}
