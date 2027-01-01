package com.sheralle.knightsedge.casting;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.*;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.network.NetworkHooks;

/** Optional tank controls reached only through a real, unassigned brick surface. */
public final class CastingFurnacePanelV052 extends AbstractContainerMenu {
    public final BlockPos owner,wall;
    private final CastingFuelEntityV009 fuel;
    private final UUID assembly;
    private final BlockHitResult entry;
    private final SimpleContainer preview=new SimpleContainer(2);
    private final ContainerData data;
    private long lastAction=Long.MIN_VALUE;
    private int result;
    public CastingFurnacePanelV052(int id,Inventory inv,FriendlyByteBuf buf){this(id,inv,buf.readBlockPos(),buf.readBlockPos(),new Vec3(buf.readDouble(),buf.readDouble(),buf.readDouble()),buf.readEnum(Direction.class),null);}
    private CastingFurnacePanelV052(int id,Inventory inv,BlockPos owner,BlockPos wall,Vec3 point,Direction face,CastingFuelEntityV009 fuel){
        super(CastingRegistry.FURNACE_PANEL.get(),id);this.viewer=inv.player.getUUID();this.owner=owner.immutable();this.wall=wall.immutable();this.fuel=fuel;
        this.assembly=fuel==null?null:fuel.assemblyId();entry=new BlockHitResult(point,face,wall,false);
        data=fuel==null?new SimpleContainerData(10):new ContainerData(){
            public int get(int i){
                var tank=fuel.tankPayload();
                int height=fuel.processHeight();
                int amount=tank==null?0:tank.getInt("Amount");
                Player p=fuel.getLevel()==null?null:fuel.getLevel().getPlayerByUUID(viewer);
                return switch(i){
                    case 0->height;
                    case 1->tank!=null?1:0;
                    case 2->amount;
                    case 3->Math.max(0,(height-2)*200);
                    case 4->tank==null?0:tank.getString("Phase").equals("SOLID")?1:0;
                    case 5->CastingGrowthV009.panelShell(fuel)?1:0;
                    case 6->result;
                    case 7->p!=null&&selectedTank(p)>=0?1:0;
                    case 8->tank==null?0:Math.min(amount,200);
                    case 9->tank==null||height<4?0:Math.max(0,Math.min(200,amount-200));
                    default->0;
                };
            }
            public void set(int i,int value){}public int getCount(){return 10;}
        };
        // Slot 0 = lower tank cell (H3 single slot / H4 bottom slot, 0–200 mB).
        addSlot(new Slot(preview,0,150,42){
            public boolean isActive(){return state(0)>=3;}
            public boolean mayPlace(ItemStack s){return false;}
            public boolean mayPickup(Player p){return false;}
        });
        // Slot 1 = upper tank cell (H4 only, 200–400 mB).
        addSlot(new Slot(preview,1,150,22){
            public boolean isActive(){return state(0)>=4;}
            public boolean mayPlace(ItemStack s){return false;}
            public boolean mayPickup(Player p){return false;}
        });
        for(int row=0;row<3;row++)for(int col=0;col<9;col++)addSlot(new Slot(inv,col+row*9+9,8+col*18,103+row*18));
        for(int col=0;col<9;col++)addSlot(new Slot(inv,col,8+col*18,161));
        addDataSlots(data);
    }
    public int state(int i){return data.get(i);}
    public static boolean blankSurface(Level level,CastingWorldContextV009.Binding binding,BlockHitResult hit,Vec3 eye){
        return binding!=null&&blankSurface(level,binding.layout,binding.owner,binding.tank,hit,eye);
    }
    private static boolean blankSurface(Level level,CastingStructureV009.Layout p,BlockPos owner,boolean tank,BlockHitResult hit,Vec3 eye){
        if(!level.hasChunkAt(hit.getBlockPos())||!level.getBlockState(hit.getBlockPos()).is(Blocks.DEEPSLATE_BRICKS))return false;
        var offset=hit.getBlockPos().subtract(owner);
        var cell=p.cells().stream().filter(c->c.offset().equals(offset)).findFirst().orElse(null);
        if(cell==null||cell.role()!=null||cell.tankCandidate())return false;
        var local=CastingHollow.inverseD4(hit.getLocation().subtract(owner.getX(),owner.getY(),owner.getZ()),p.front(),p.mirrored()).scale(16).add(16,0,32);
        // The frozen pressure frame shares the brick's outer plane; an occlusion ray alone
        // cannot distinguish its coplanar frame from stone. Exclude its actual authored envelope.
        if(local.y>=18-1e-6&&local.y<=29+1e-6
            &&(local.x<=16+1e-6&&local.z>=47.5-1e-6||local.x<=.5+1e-6&&local.z>=32-1e-6))return false;
        var wall=CastingWallDataV009.cell(p.height(),tank,p.front(),p.mirrored(),offset);if(wall==null)return false;
        Vec3 end=eye.add(hit.getLocation().subtract(eye).scale(1.001));
        // A metal instrument, functional recess, aperture or overlaid BER surface cannot pass this proof.
        return CastingNativeV009.sameSurface(wall.occlusion().clip(eye,end,hit.getBlockPos()),hit);
    }
    public static boolean open(PlayerInteractEvent.RightClickBlock event){
        if(event.getHand()!=InteractionHand.MAIN_HAND||event.getEntity().isShiftKeyDown()
            ||!event.getItemStack().isEmpty()&&!event.getItemStack().is(CastingRegistry.TANK.get().asItem())
            ||event.getUseBlock()==Event.Result.DENY||event.getUseItem()==Event.Result.DENY)return false;
        var level=event.getLevel();var binding=CastingWorldContextV009.binding(level,event.getPos());
        CastingFuelEntityV009 candidate=null;
        if(binding!=null&&level.getBlockEntity(binding.owner) instanceof CastingFuelEntityV009 f)candidate=f;
        if(candidate==null)for(var root:BlockPos.betweenClosed(event.getPos().offset(-2,-3,-2),event.getPos().offset(2,0,2))){
            if(!level.hasChunkAt(root)||!(level.getBlockEntity(root) instanceof CastingFuelEntityV009 f)
                ||!blankSurface(level,f.layout(),root,false,event.getHitVec(),event.getEntity().getEyePosition()))continue;
            if(candidate!=null)return false;candidate=f;
        }
        if(candidate==null||!blankSurface(level,candidate.layout(),candidate.getBlockPos(),candidate.physicalTank(),event.getHitVec(),event.getEntity().getEyePosition()))return false;
        if(level.isClientSide){event.setCanceled(true);event.setCancellationResult(InteractionResult.CONSUME);return true;}
        var f=candidate;
        if(!(event.getEntity() instanceof ServerPlayer player)||!CastingGrowthV009.panelShell(f)||!allowed(player,f,event.getHitVec()))return false;
        if(player.containerMenu instanceof CastingFurnacePanelV052 old&&old.owner.equals(f.getBlockPos())){event.setCanceled(true);event.setCancellationResult(InteractionResult.CONSUME);return true;}
        var hit=event.getHitVec();NetworkHooks.openScreen(player,new SimpleMenuProvider((id,inv,p)->new CastingFurnacePanelV052(id,inv,f.getBlockPos(),event.getPos(),hit.getLocation(),hit.getDirection(),f),Component.translatable("casting.knights_edge.panel.title")),buf->{buf.writeBlockPos(f.getBlockPos());buf.writeBlockPos(event.getPos());buf.writeDouble(hit.getLocation().x);buf.writeDouble(hit.getLocation().y);buf.writeDouble(hit.getLocation().z);buf.writeEnum(hit.getDirection());});
        event.setCanceled(true);event.setCancellationResult(InteractionResult.CONSUME);return true;
    }
    private static boolean allowed(Player p,CastingFuelEntityV009 f,BlockHitResult hit){
        var level=p.level();if(!p.isAlive()||!p.mayBuild()||!level.hasChunkAt(f.getBlockPos())||!level.hasChunkAt(hit.getBlockPos())
            ||!level.mayInteract(p,hit.getBlockPos())||!level.mayInteract(p,f.getBlockPos())
            ||!p.mayUseItemAt(hit.getBlockPos(),hit.getDirection(),ItemStack.EMPTY))return false;
        var end=CastingNativeV009.bellowsEnd(p.getEyePosition(),hit.getLocation(),p.getBlockReach());
        return end!=null&&CastingNativeV009.sameSurface(level.clip(new ClipContext(p.getEyePosition(),end,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,p)),hit);
    }
    public boolean stillValid(Player player){
        return fuel==null?player.level().isClientSide:player.level()==fuel.getLevel()&&player.level().getBlockEntity(owner)==fuel
            &&assembly.equals(fuel.assemblyId())&&CastingGrowthV009.panelShell(fuel)&&allowed(player,fuel,entry);
    }
    public boolean clickMenuButton(Player player,int button){
        if(!(player instanceof ServerPlayer server)||player.containerMenu!=this||button<0||button>1||!stillValid(player)||lastAction==player.level().getGameTime())return false;
        lastAction=player.level().getGameTime();
        if(fuel.processHeight()<3){result=1;feedback(server);return false;}
        int slot=selectedTank(server);
        boolean changed=CastingGrowthV009.panelTank(fuel,server,button==0,slot);result=changed?0:2;feedback(server);broadcastChanges();return changed;
    }
    private void feedback(ServerPlayer p){p.displayClientMessage(Component.translatable("casting.knights_edge.panel.result."+result),true);}
    private static ItemStack displayTank(CompoundTag paid,int slotAmount){
        ItemStack icon=new ItemStack(CastingRegistry.TANK.get());
        CompoundTag liquid=paid.copy();
        liquid.putInt("Capacity",200);
        liquid.putInt("Amount",Math.max(0,Math.min(200,slotAmount)));
        if(liquid.getInt("Amount")==0){
            liquid.remove("Identity");
            liquid.putString("Phase","LIQUID");
            liquid.putInt("ColdTicks",0);
            liquid.putInt("RemeltTicks",0);
        }
        CompoundTag cargo=new CompoundTag();
        cargo.putInt("Version",1);
        cargo.put("Liquid",liquid);
        icon.getOrCreateTag().put("CastingTankPayload",cargo);
        return icon;
    }
    public void broadcastChanges(){
        if(fuel!=null){
            var paid=fuel.tankPayload();
            int height=fuel.processHeight();
            if(paid!=null&&height>=3){
                int total=paid.getInt("Amount");
                preview.setItem(0,displayTank(paid,height>=4?Math.min(total,200):total));
                preview.setItem(1,height>=4?displayTank(paid,Math.max(0,total-200)):ItemStack.EMPTY);
            }else{
                preview.setItem(0,ItemStack.EMPTY);
                preview.setItem(1,ItemStack.EMPTY);
            }
        }
        super.broadcastChanges();
    }
    public ItemStack quickMoveStack(Player player,int index){
        if(index<0||index>=slots.size()||!stillValid(player))return ItemStack.EMPTY;
        if(index<2){
            if(player instanceof ServerPlayer server&&fuel!=null&&fuel.tankPayload()!=null&&lastAction!=player.level().getGameTime()){
                if(index==1&&fuel.processHeight()<4)return ItemStack.EMPTY;
                lastAction=player.level().getGameTime();
                boolean changed=CastingGrowthV009.panelTank(fuel,server,false,-1);
                result=changed?0:2;feedback(server);broadcastChanges();
            }
            return ItemStack.EMPTY;
        }
        var slot=slots.get(index);var stack=slot.getItem();if(stack.isEmpty())return ItemStack.EMPTY;
        if(player instanceof ServerPlayer server&&fuel!=null&&fuel.processHeight()>=3&&fuel.tankPayload()==null
            &&stack.is(CastingRegistry.TANK.get().asItem())&&stack.getCount()==1&&lastAction!=player.level().getGameTime()){
            lastAction=player.level().getGameTime();
            boolean changed=CastingGrowthV009.panelTank(fuel,server,true,slot.getContainerSlot());
            result=changed?0:2;feedback(server);broadcastChanges();
            return ItemStack.EMPTY;
        }
        var before=stack.copy();
        if(!moveItemStackTo(stack,index<29?29:2,index<29?38:29,false))return ItemStack.EMPTY;
        if(stack.isEmpty())slot.set(ItemStack.EMPTY);else slot.setChanged();
        return before;
    }
    public boolean canTakeItemForPickAll(ItemStack stack,Slot slot){return slot.container!=preview;}
    public void clicked(int slot,int button,ClickType type,Player player){
        if(slot==0||slot==1){
            if(type==ClickType.QUICK_MOVE){quickMoveStack(player,slot);return;}
            if(type!=ClickType.PICKUP||!(player instanceof ServerPlayer server)||player.containerMenu!=this||!stillValid(player)||fuel==null||lastAction==player.level().getGameTime())return;
            int height=fuel.processHeight();
            if(height<3){lastAction=player.level().getGameTime();result=1;feedback(server);return;}
            if(slot==1&&height<4)return;
            lastAction=player.level().getGameTime();
            boolean changed;
            if(fuel.tankPayload()!=null){
                changed=CastingGrowthV009.panelTank(fuel,server,false,-1);
            }else if(!getCarried().isEmpty()){
                changed=CastingGrowthV009.panelTankFromCursor(fuel,server);
            }else{
                changed=CastingGrowthV009.panelTank(fuel,server,true,selectedTank(server));
            }
            result=changed?0:2;feedback(server);broadcastChanges();
            return;
        }
        super.clicked(slot,button,type,player);
    }
    private final UUID viewer;
    private static int selectedTank(Player player){
        if(player.getMainHandItem().is(CastingRegistry.TANK.get().asItem()))return player.getInventory().selected;
        for(int i=0;i<36;i++)if(player.getInventory().getItem(i).is(CastingRegistry.TANK.get().asItem()))return i;
        return player.getOffhandItem().is(CastingRegistry.TANK.get().asItem())?40:-1;
    }
}
