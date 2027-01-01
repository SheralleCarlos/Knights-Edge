package com.sheralle.knightsedge.casting;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.*;

/** Real outlet surfaces normalize native placement intent, never world blocks or client hit packets. */
public final class CastingPipeItem extends BlockItem {
    public CastingPipeItem(Block block,Properties properties){super(block,properties);}
    @Override public InteractionResult place(BlockPlaceContext context){
        BlockPlaceContext actual=outletContext(context);
        return actual==null?InteractionResult.FAIL:super.place(actual);
    }
    private static BlockPlaceContext outletContext(BlockPlaceContext context){
        var level=context.getLevel();var player=context.getPlayer();
        if(player==null)return context;
        BlockPos clicked=context.replacingClickedOnBlock()?context.getClickedPos():
            context.getClickedPos().relative(context.getClickedFace().getOpposite());
        var binding=CastingWorldContextV009.binding(level,clicked);
        if(binding==null)return context;
        Vec3 owner=new Vec3(binding.owner.getX(),binding.owner.getY(),binding.owner.getZ());
        if(!CastingLowAdapterV018.outletSurface(binding.layout,binding.tank,context.getClickLocation().subtract(owner)))return context;
        Vec3 eye=player.getEyePosition(),end=eye.add(player.getLookAngle().scale(player.getBlockReach()));
        for(BlockPos cell:BlockPos.betweenClosed(BlockPos.containing(eye),BlockPos.containing(end)))
            if(!level.hasChunkAt(cell))return rejected(context);
        BlockHitResult first=level.clip(new ClipContext(eye,end,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,player));
        if(first.getType()!=HitResult.Type.BLOCK || !first.getBlockPos().equals(clicked)
            || first.getDirection()!=context.getClickedFace()
            || !CastingLowAdapterV018.outletSurface(binding.layout,binding.tank,first.getLocation().subtract(owner))
            || !binding.active() || CastingWorldContextV009.binding(level,clicked)!=binding)return rejected(context);
        Direction travel=binding.layout.role(CastingStructureV009.Role.OUTLET).facing();
        BlockPos target=CastingLowAdapterV018.output(binding.owner,binding.layout,binding.tank).relative(travel);
        AABB targetBox=new AABB(target);var border=level.getWorldBorder();
        if(targetBox.distanceToSqr(eye)>player.getBlockReach()*player.getBlockReach()
            || targetBox.minX<border.getMinX() || targetBox.maxX>border.getMaxX()
            || targetBox.minZ<border.getMinZ() || targetBox.maxZ>border.getMaxZ())return rejected(context);
        if(!level.hasChunkAt(target) || level.isOutsideBuildHeight(target) || !player.mayBuild()
            || !level.mayInteract(player,clicked) || !level.mayInteract(player,target)
            || !player.mayUseItemAt(target,travel,context.getItemInHand()))return rejected(context);
        // BlockItem still owns replaceability, entity obstruction, Forge snapshots/events, debit and rollback.
        var placed=BlockPlaceContext.at(context,target,travel);
        return placed.getClickedPos().equals(target) && placed.canPlace()?placed:rejected(context);
    }
    private static BlockPlaceContext rejected(BlockPlaceContext context){
        if(context.getPlayer() instanceof ServerPlayer player)
            CastingNativeV009.message(player,"casting.knights_edge.msg.pipe_blocked");
        return null;
    }
}
