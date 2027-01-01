package com.sheralle.knightsedge.casting;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.*;
import net.minecraft.world.phys.*;

/** Shared native interaction validation; never accepts client crafting/balance results. */
public final class CastingNativeV009 {
    static CastingStructureV009.Role role(CastingAssemblyLayout.Role old) {
        if (old == null) return null;
        return switch (old) {
            case MATERIAL -> CastingStructureV009.Role.MATERIAL;
            case FLUX -> CastingStructureV009.Role.FLUX;
            case OUTLET -> CastingStructureV009.Role.OUTLET;
            case BELLOWS -> CastingStructureV009.Role.BELLOWS;
            default -> null;
        };
    }
    public static InteractionResult module(Level level, BlockPos pos, CastingAssemblyLayout.Role role,
            Player player, InteractionHand hand, BlockHitResult hit, CastingModuleEntity module) {
        var mapped = role(role); if (mapped == null) return null;
        // Bellows has no input inventory. Return placement before unbound/legacy owner routing.
        if (mapped == CastingStructureV009.Role.BELLOWS
            && (building(level,mapped,player.getItemInHand(hand))
                || hand==InteractionHand.OFF_HAND && player.getItemInHand(hand).isEmpty()
                    && building(level,mapped,player.getMainHandItem()))) return InteractionResult.PASS;
        CastingFuelEntityV009 fuel = module.fuelController();
        if (fuel == null && !level.isClientSide) fuel = CastingStructureCacheV009.candidate(level, pos, role);
        if (fuel == null && !module.v009()) return null;
        return use(level, pos, mapped, player, hand, hit, fuel);
    }
    static InteractionResult use(Level level, BlockPos pos, CastingStructureV009.Role role,
            Player player, InteractionHand hand, BlockHitResult hit, CastingFuelEntityV009 fuel) {
        var held=player.getItemInHand(hand);
        if(building(level,role,held) || hand==InteractionHand.OFF_HAND && held.isEmpty()
            && building(level,role,player.getMainHandItem()))return InteractionResult.PASS;
        // Outlet item use is ordinary pipe/block placement, never a machine insertion.
        if (role == CastingStructureV009.Role.OUTLET && (!player.getItemInHand(hand).isEmpty()
            || hand==InteractionHand.OFF_HAND && !player.getMainHandItem().isEmpty())) return InteractionResult.PASS;
        if (hit.getType() != HitResult.Type.BLOCK || !pos.equals(hit.getBlockPos())
            || !Double.isFinite(hit.getLocation().x) || !Double.isFinite(hit.getLocation().y) || !Double.isFinite(hit.getLocation().z)) {
            if (role==CastingStructureV009.Role.OUTLET && player instanceof ServerPlayer server) {
                message(server,"casting.knights_edge.msg.valve_bad_hit"); return InteractionResult.CONSUME;
            }
            return InteractionResult.FAIL;
        }
        if (role==CastingStructureV009.Role.OUTLET && !level.hasChunkAt(pos)) {
            if(player instanceof ServerPlayer server)message(server,"casting.knights_edge.msg.valve_unloaded");
            return InteractionResult.CONSUME;
        }
        Direction front = level.getBlockState(pos).hasProperty(CastingFuelBlockV009.FACING)
            ? level.getBlockState(pos).getValue(CastingFuelBlockV009.FACING)
            : level.getBlockState(pos).hasProperty(CastingModuleBlock.FACING) ? level.getBlockState(pos).getValue(CastingModuleBlock.FACING) : null;
        // Facing is applied once by the installed cell. The native ray below uses the
        // same frozen convex surfaces as client pickup, not a generic port selection box.
        boolean valveSurface=role==CastingStructureV009.Role.OUTLET && CastingWorldShapesV009.valveOperationHit(level,pos,hit);
        boolean fuelTray=role==CastingStructureV009.Role.FUEL && fuel!=null
            && fuelTrayHit(pos,front,fuel.layout().mirrored(),player.getEyePosition(),hit);
        if (role != CastingStructureV009.Role.BELLOWS && !valveSurface && hit.getDirection() != front && !fuelTray) {
            // A bucket aimed at this machine must not fall through into vanilla lava placement.
            if(role==CastingStructureV009.Role.FUEL){
                if(player instanceof ServerPlayer server)server.displayClientMessage(net.minecraft.network.chat.Component.translatable("casting.knights_edge.fuel.aim_opening"),true);
                return InteractionResult.CONSUME;
            }
            return InteractionResult.PASS;
        }
        if (level.isClientSide) return fuel != null || role == CastingStructureV009.Role.FUEL ? InteractionResult.CONSUME : InteractionResult.PASS;
        if (!(player instanceof ServerPlayer server)) return InteractionResult.FAIL;
        Vec3 eye = player.getEyePosition();
        boolean outlet=role==CastingStructureV009.Role.OUTLET;
        Vec3 end = role==CastingStructureV009.Role.BELLOWS || outlet ? bellowsEnd(eye,hit.getLocation(),player.getBlockReach())
            : eye.add(player.getLookAngle().scale(player.getBlockReach()));
        if(end==null){
            message(server,outlet?"casting.knights_edge.msg.valve_unreachable"
                :"casting.knights_edge.msg.bellows_out_of_reach");return InteractionResult.CONSUME;
        }
        if(outlet)for(BlockPos cell:BlockPos.betweenClosed(BlockPos.containing(eye),BlockPos.containing(end)))if(!level.hasChunkAt(cell)){
            message(server,"casting.knights_edge.msg.valve_sight_unloaded");return InteractionResult.CONSUME;
        }
        ClipContext ray=new ClipContext(eye,end,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,player);
        CastingWorldShapesV009.ValveProof valveProof=outlet?CastingWorldShapesV009.validateValve(level,pos,player,hit,eye,end):null;
        BlockHitResult actual = outlet?(valveProof==null?BlockHitResult.miss(end,hit.getDirection(),pos):valveProof.hit()):level.clip(ray);
        // Use the same bounded exact cross-cell pickup as the client; an already-hooked result is idempotent.
        if(role==CastingStructureV009.Role.BELLOWS)actual=CastingSelection.afterClip(actual,level,ray);
        if (actual.getType() != HitResult.Type.BLOCK || !actual.getBlockPos().equals(pos)
            || role != CastingStructureV009.Role.BELLOWS && actual.getDirection() != front
                && !(outlet && valveProof!=null)
                && !(role==CastingStructureV009.Role.FUEL && fuel!=null && fuelTrayHit(pos,front,fuel.layout().mirrored(),eye,actual))
            || outlet && (!sameSurface(actual,hit) || valveProof==null || !valveProof.current(level))) {
            if(outlet){
                message(server,"casting.knights_edge.msg.valve_blocked");return InteractionResult.CONSUME;
            }
            if(role==CastingStructureV009.Role.BELLOWS){
                message(server,"casting.knights_edge.msg.bellows_blocked");return InteractionResult.CONSUME;
            }
            return role==CastingStructureV009.Role.FUEL?InteractionResult.CONSUME:InteractionResult.FAIL;
        }
        if (!player.mayBuild() || !level.mayInteract(player, pos)
            || !player.mayUseItemAt(pos, actual.getDirection(), player.getItemInHand(hand))) {
            message(server, "casting.knights_edge.msg.no_machine_perm"); return InteractionResult.CONSUME;
        }
        if (fuel == null) { message(server, "casting.knights_edge.msg.struct_or_fuel_unloaded"); return InteractionResult.CONSUME; }
        if (!level.mayInteract(player, fuel.getBlockPos())
            || !player.mayUseItemAt(fuel.getBlockPos(), actual.getDirection(), player.getItemInHand(hand))) {
            message(server, "casting.knights_edge.msg.no_fuel_perm"); return InteractionResult.CONSUME;
        }
        return fuel.directUse(server, hand, pos, role, outlet?actual:null,valveProof) ? InteractionResult.SUCCESS : InteractionResult.CONSUME;
    }
    /** Actual nearest tray hit, reached through the frozen front opening (model-local units/16).
     * Opening x=2..14,y=5..10.2,z=16; the low tray is below its sill. This does not
     * accept the exterior roof, side/back approach, or a synthetic surface behind an occluder.
     * Native use still performs the server raycast, reach and permission checks afterwards.
     */
    public static boolean fuelTrayHit(BlockPos root,Direction front,boolean mirror,Vec3 eye,BlockHitResult hit){
        if(front==null || !front.getAxis().isHorizontal() || eye==null || hit==null || hit.getType()!=HitResult.Type.BLOCK
            || !hit.getBlockPos().equals(root) || hit.getDirection()!=Direction.UP)return false;
        Vec3 origin=Vec3.atLowerCornerOf(root),a=CastingHollow.inverseD4(eye.subtract(origin),front,mirror),b=CastingHollow.inverseD4(hit.getLocation().subtract(origin),front,mirror);
        if(!Double.isFinite(a.x)||!Double.isFinite(a.y)||!Double.isFinite(a.z)||!Double.isFinite(b.x)||!Double.isFinite(b.y)||!Double.isFinite(b.z)
            || a.z<=1 || b.z>=1 || b.z<1.0/16 || b.x<1.0/16 || b.x>15.0/16 || b.y<1.0/16 || b.y>5.0/16)return false;
        double t=(1-a.z)/(b.z-a.z),x=a.x+(b.x-a.x)*t,y=a.y+(b.y-a.y)*t;
        return t>0 && t<1 && x>2.0/16 && x<14.0/16 && y>5.0/16 && y<10.2/16;
    }
    static boolean sameSurface(BlockHitResult actual,BlockHitResult supplied) {
        return actual!=null && supplied!=null && actual.getType()==HitResult.Type.BLOCK && supplied.getType()==HitResult.Type.BLOCK
            && actual.getBlockPos().equals(supplied.getBlockPos()) && actual.getDirection()==supplied.getDirection()
            && actual.getLocation().distanceToSqr(supplied.getLocation())<=1e-8;
    }
    /** Validate the genuine native hit direction from the current server eye, never extend reach or trust a pose. */
    static Vec3 bellowsEnd(Vec3 eye,Vec3 point,double reach) {
        if(eye==null || point==null || !Double.isFinite(eye.x) || !Double.isFinite(eye.y) || !Double.isFinite(eye.z)
            || !Double.isFinite(point.x) || !Double.isFinite(point.y) || !Double.isFinite(point.z)
            || !Double.isFinite(reach) || reach<=0)return null;
        Vec3 travel=point.subtract(eye);double distance=travel.lengthSqr(),limit=reach*reach;
        if(!Double.isFinite(distance) || !Double.isFinite(limit) || distance<1e-12 || distance>limit)return null;
        Vec3 end=eye.add(travel.scale(reach/Math.sqrt(distance)));
        return Double.isFinite(end.x) && Double.isFinite(end.y) && Double.isFinite(end.z)?end:null;
    }
    private static boolean building(Level level, CastingStructureV009.Role role, net.minecraft.world.item.ItemStack held) {
        if (!(held.getItem() instanceof net.minecraft.world.item.BlockItem)) return false;
        if (role == CastingStructureV009.Role.BELLOWS) return true;
        boolean known = CastingHeat.burnTime(held) > 0 || held.is(CastingRegistry.FLUX.get())
            || CastingRecipe.all(level,CastingRecipe.Operation.MELT).stream().anyMatch(recipe->recipe.ingredient.test(held));
        return !known;
    }
    static void message(ServerPlayer player, String key) {
        player.displayClientMessage(net.minecraft.network.chat.Component.translatable(key), true);
    }
    private CastingNativeV009() {}
}
