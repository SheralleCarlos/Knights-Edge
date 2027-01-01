package com.sheralle.knightsedge.casting;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** Approved flush inlets, lower-relative model units; native picked cells redirect to the owner. */
public final class CastingPorts {
    public enum Port { NONE, MATERIAL, FLUX, FUEL, OUTLET }
    public static int yaw(Direction facing) { return switch (facing) { case EAST -> 90; case SOUTH -> 180; case WEST -> 270; default -> 0; }; }
    public static Vec3 local(BlockPos lower, Direction facing, Vec3 worldHit) {
        double x = (worldHit.x - lower.getX()) * 16 - 8, z = (worldHit.z - lower.getZ()) * 16 - 8;
        double radians = Math.toRadians(yaw(facing)), c = Math.cos(radians), s = Math.sin(radians);
        return new Vec3(c * x + s * z + 8, (worldHit.y - lower.getY()) * 16, -s * x + c * z + 8);
    }
    public static Port port(BlockPos lower, Direction facing, BlockHitResult hit) {
        Vec3 p = local(lower, facing, hit.getLocation());
        Direction front = facing;
        if (hit.getDirection() == front && box(p, 3.75, 22.25, 2, 12.25, 25.75, 3)) return Port.MATERIAL;
        if (hit.getDirection() == Direction.UP && box(p, 16.2, 24.4, 8.2, 19.8, 24.75, 11.8)) return Port.FLUX;
        if (hit.getDirection() == front && box(p, 3.75, 5.05, 2, 12.25, 9.1, 2.3)) return Port.FUEL;
        if (hit.getDirection() == front.getOpposite() && box(p, 6, 16, 15.99, 10, 20, 16.01)) return Port.OUTLET;
        return Port.NONE;
    }
    public static boolean validHit(BlockPos clicked, BlockHitResult hit) {
        if (!clicked.equals(hit.getBlockPos()) || hit.getType() != net.minecraft.world.phys.HitResult.Type.BLOCK) return false;
        Vec3 p = hit.getLocation(); double epsilon = .0001;
        return Double.isFinite(p.x) && Double.isFinite(p.y) && Double.isFinite(p.z) && p.x >= clicked.getX() - epsilon && p.x <= clicked.getX() + 1 + epsilon && p.y >= clicked.getY() - epsilon && p.y <= clicked.getY() + 1 + epsilon && p.z >= clicked.getZ() - epsilon && p.z <= clicked.getZ() + 1 + epsilon;
    }
    public static boolean moduleHit(CastingAssemblyLayout.Role role,BlockPos module,Direction front,BlockHitResult hit){
        Vec3 p=local(module,front,hit.getLocation());
        Direction normal=switch(role){case FLUX->Direction.UP;case BELLOWS->front.getClockWise();case OUTLET->front.getOpposite();default->front;};
        if(hit.getDirection()!=normal)return false;
        return switch(role){
            case CONTROLLER->box(p,3,4,0,13,12,2);
            case MATERIAL->box(p,2,8,0,14,13.5,2);
            case FLUX->box(p,10.5,15.25,4.5,13.5,16,7.5);
            case BELLOWS->box(p,13,3,3,16,13,13);
            case GAUGE->box(p,3,6,0,13,13,1);
            case OUTLET->box(p,6,.5,14,10,4,16);
        };
    }
    public static boolean frontFuelHit(CastingMachineEntity controller,BlockPos picked,BlockHitResult hit) {
        var access=CastingHollow.is(controller)?CastingHollow.frontAccess(controller.getLevel().isClientSide):CastingAssemblyLayout.frontAccess(controller.getLevel().isClientSide);
        if(access==null || !(CastingHollow.is(controller)?CastingHollow.validHit(controller.getLevel().getBlockState(picked),controller.getLevel(),picked,hit):validHit(picked,hit)) || !CastingAssembly.cell(controller,access.module()).equals(picked))return false;
        Direction front=controller.getBlockState().getValue(CastingMachineBlock.FACING);
        if(hit.getDirection()!=CastingAssembly.facing(access.face(),front))return false;
        Vec3 p=local(picked,front,hit.getLocation());var b=access.fuel();
        return box(p,b.minX,b.minY,b.minZ,b.maxX,b.maxY,b.maxZ);
    }
    public static boolean frontFuelHit(CastingMachineEntity controller,BlockPos picked,BlockHitResult hit,ServerPlayer player) {
        return frontFuelHit(controller,picked,hit,(Player)player,InteractionHand.MAIN_HAND);
    }
    public static boolean frontFuelHit(CastingMachineEntity controller,BlockPos picked,BlockHitResult hit,ServerPlayer player,InteractionHand hand) {
        return frontFuelHit(controller,picked,hit,(Player)player,hand);
    }
    public static boolean frontFuelHit(CastingMachineEntity controller,BlockPos picked,BlockHitResult hit,Player player) {
        return frontFuelHit(controller,picked,hit,player,InteractionHand.MAIN_HAND);
    }
    public static boolean frontFuelHit(CastingMachineEntity controller,BlockPos picked,BlockHitResult hit,Player player,InteractionHand hand) {
        return frontFuelHit(controller,picked,hit,player,hand,false);
    }
    static boolean formationFuelHit(CastingMachineEntity controller,BlockPos picked,BlockHitResult hit,ServerPlayer player,InteractionHand hand) {
        return frontFuelHit(controller,picked,hit,player,hand,true);
    }
    private static boolean frontFuelHit(CastingMachineEntity controller,BlockPos picked,BlockHitResult hit,Player player,InteractionHand hand,boolean forming) {
        if(forming){
            if(!CastingHollow.is(controller) || controller.footprintReady() || !player.getItemInHand(hand).isEmpty() || player.isShiftKeyDown()
                || CastingAssembly.readiness(controller,true)!=CastingFootprint.READY)return false;
        }else if(!CastingHollow.is(controller) || !controller.footprintReady())return frontFuelHit(controller,picked,hit);
        var level=controller.getLevel();if(level==null)return false;var access=CastingHollow.frontAccess(level.isClientSide);
        if(access==null || !controller.stillValid(player))return false;
        BlockPos gauge=CastingAssembly.cell(controller,access.module());
        if(forming){
            var pickedCell=CastingAssembly.plan(controller).cells().stream().filter(c->CastingAssembly.cell(controller,c.offset()).equals(picked)).findFirst().orElse(null);
            if(pickedCell==null)return false;
            if(level.getBlockState(picked).is(net.minecraft.world.level.block.Blocks.DEEPSLATE_BRICKS)){
                if(pickedCell.role()!=null || !validHit(picked,hit))return false;
            }else{
                // A repaired assembly can still pick its original gauge or chamber wall.
                // Only the existing generation-bound member may claim that exact surface.
                if(pickedCell.role()!=null && pickedCell.role()!=CastingAssemblyLayout.Role.GAUGE
                    || !(level.getBlockEntity(picked) instanceof CastingModuleEntity member) || member.controller()!=controller
                    || !CastingHollow.validHit(level.getBlockState(picked),level,picked,hit))return false;
            }
            for(var aperture:access.chain()){
                BlockPos cell=CastingAssembly.cell(controller,aperture.cell());
                if(aperture.cell().equals(access.target())){if(level.getBlockEntity(cell)!=controller)return false;}
                else if(!(level.getBlockEntity(cell) instanceof CastingModuleEntity module) || module.controller()!=controller)return false;
            }
        }else if(!CastingAssembly.frontFuelReady(controller,gauge)
            || !(level.getBlockEntity(picked) instanceof CastingModuleEntity member) || member.controller()!=controller
            || !CastingHollow.validHit(level.getBlockState(picked),level,picked,hit))return false;
        Direction front=controller.getBlockState().getValue(CastingMachineBlock.FACING);
        // The native picked wall and the traversed inlet both retain protection checks.
        if(!player.mayBuild() || !level.mayInteract(player,picked) || !player.mayUseItemAt(picked,hit.getDirection(),player.getItemInHand(hand))
            || player.distanceToSqr(picked.getX()+.5,picked.getY()+.5,picked.getZ()+.5)>64 || !level.mayInteract(player,gauge)
            || player.distanceToSqr(gauge.getX()+.5,gauge.getY()+.5,gauge.getZ()+.5)>64
            || !player.mayUseItemAt(gauge,front,player.getItemInHand(hand)))return false;
        if(forming && hit.getDirection()!=CastingAssembly.facing(access.face(),front))return false;
        var opening=access.chain().stream().filter(p->p.cell().equals(access.module())).findFirst().orElse(null);
        if(opening==null)return false;
        Vec3 eye=player.getEyePosition(),start=local(gauge,front,eye),end=local(gauge,front,hit.getLocation());
        var mouth=access.fuel();
        if(!Double.isFinite(start.x) || !Double.isFinite(start.y) || !Double.isFinite(start.z)
            || !Double.isFinite(end.x) || !Double.isFinite(end.y) || !Double.isFinite(end.z)
            || start.z>=mouth.minZ-.0001 || end.z<mouth.maxZ)return false;
        double dz=end.z-start.z;if(dz<=0)return false;
        // Both endpoints of the mouth's actual wall-depth segment must stay within its
        // existing X/Y aperture. No enlarged depth-only acceptance box or invented hit.
        for(double plane:new double[]{mouth.minZ,mouth.maxZ}){
            double t=(plane-start.z)/dz;if(t<0 || t>1)return false;
            Vec3 crossing=start.lerp(end,t);
            if(!box(crossing,mouth.minX,mouth.minY,mouth.minZ,mouth.maxX,mouth.maxY,mouth.maxZ))return false;
        }
        // Ownership of the complete aperture chain was checked above. After crossing
        // both real mouth planes, a downward ray can legitimately meet the chamber
        // floor (UP normal). Its closest native hit, not a virtual horizontal tube,
        // remains authoritative for obstruction and the actual submitted face.
        Vec3 travel=hit.getLocation().subtract(eye);if(travel.lengthSqr()<1e-12)return false;
        Vec3 rayEnd=hit.getLocation().add(travel.normalize().scale(.0001));
        // Never force chunks while validating a supplied hit, including the tiny boundary
        // extension needed for native clip to include a hit lying exactly on a surface.
        for(BlockPos cell:BlockPos.betweenClosed(BlockPos.containing(eye),BlockPos.containing(rayEnd)))if(!level.hasChunkAt(cell))return false;
        BlockHitResult nativeHit=level.clip(new ClipContext(eye,rayEnd,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,player));
        return nativeHit.getType()==HitResult.Type.BLOCK && nativeHit.getBlockPos().equals(picked)
            && nativeHit.getDirection()==hit.getDirection() && nativeHit.getLocation().distanceToSqr(hit.getLocation())<=1e-8;
    }
    public static boolean gaugeReadHit(CastingMachineEntity controller,BlockPos picked,BlockHitResult hit) {
        var access=CastingHollow.is(controller)?CastingHollow.frontAccess(controller.getLevel().isClientSide):CastingAssemblyLayout.frontAccess(controller.getLevel().isClientSide);
        if(access==null || !(CastingHollow.is(controller)?CastingHollow.validHit(controller.getLevel().getBlockState(picked),controller.getLevel(),picked,hit):validHit(picked,hit)) || !CastingAssembly.cell(controller,access.module()).equals(picked))return false;
        Direction front=controller.getBlockState().getValue(CastingMachineBlock.FACING);
        if(hit.getDirection()!=CastingAssembly.facing(access.face(),front))return false;
        Vec3 p=local(picked,front,hit.getLocation());var b=access.gauge();
        return box(p,b.minX,b.minY,b.minZ,b.maxX,b.maxY,b.maxZ);
    }
    private static boolean box(Vec3 p, double x0, double y0, double z0, double x1, double y1, double z1) {
        double epsilon = .0001;
        return p.x >= x0 - epsilon && p.x <= x1 + epsilon && p.y >= y0 - epsilon && p.y <= y1 + epsilon && p.z >= z0 - epsilon && p.z <= z1 + epsilon;
    }
    private CastingPorts() {}
}
