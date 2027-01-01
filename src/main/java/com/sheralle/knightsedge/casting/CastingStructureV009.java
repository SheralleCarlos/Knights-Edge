package com.sheralle.knightsedge.casting;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.registries.ForgeRegistries;

/** R009 cell geometry, independent of preview translations and authored meshes. */
public final class CastingStructureV009 {
    public enum Role {
        FUEL("casting_fuel_port"), BELLOWS("casting_bellows"), OUTLET("minecraft:deepslate_bricks"),
        MATERIAL("casting_material_port"), FLUX("casting_flux_port");
        public final ResourceLocation id;
        Role(String path) { id = path.indexOf(':')>=0 ? new ResourceLocation(path) : new ResourceLocation("knights_edge", path); }
        public boolean module() { return this!=FUEL && this!=OUTLET; }
    }
    public enum Reason { READY, UNLOADED, BOUNDARY, INCOMPLETE, FACING, OWNERSHIP, PARTIAL_TANK }
    public record Cell(BlockPos offset, Role role, Direction facing, boolean tankCandidate) {}
    public record Assessment(Reason reason, BlockPos failedCell, int tankCapacity) {}
    public record Layout(int height, Direction front, boolean mirrored, List<Cell> cells) {
        public Layout {
            if (height < 2 || height > 4 || front == null || !front.getAxis().isHorizontal())
                throw new IllegalArgumentException("Invalid R009 layout");
            cells = List.copyOf(cells);
        }
        public BlockPos at(BlockPos fuel, Cell cell) { return fuel.offset(cell.offset()); }
        public Cell role(Role role) {
            for(Cell cell:cells)if(cell.role()==role)return cell;
            throw new IllegalArgumentException("Role not in layout");
        }
        public AABB bounds(BlockPos fuel) {
            int minX = 0, minZ = 0, maxX = 0, maxZ = 0;
            for (Cell cell : cells) {
                minX = Math.min(minX, cell.offset().getX()); maxX = Math.max(maxX, cell.offset().getX());
                minZ = Math.min(minZ, cell.offset().getZ()); maxZ = Math.max(maxZ, cell.offset().getZ());
            }
            return new AABB(fuel.getX() + minX, fuel.getY(), fuel.getZ() + minZ,
                fuel.getX() + maxX + 1, fuel.getY() + height, fuel.getZ() + maxZ + 1);
        }
    }
    private static final java.util.Map<Integer,Layout> CACHED = cacheLayouts();
    private static int key(int height,Direction front,boolean mirrored) { return (height-2)*16+front.ordinal()*2+(mirrored?1:0); }
    private static java.util.Map<Integer,Layout> cacheLayouts() {
        var result=new java.util.HashMap<Integer,Layout>();
        for(int height=2;height<=4;height++)for(Direction front:Direction.Plane.HORIZONTAL)for(boolean mirror:new boolean[]{false,true})
            result.put(key(height,front,mirror),createLayout(height,front,mirror));
        return java.util.Map.copyOf(result);
    }
    public static Layout layout(int height,Direction front,boolean mirrored) {
        if(height<2 || height>4 || front==null || !front.getAxis().isHorizontal())throw new IllegalArgumentException("Invalid R009 layout");
        return CACHED.get(key(height,front,mirrored));
    }
    private static Layout createLayout(int height, Direction front, boolean mirrored) {
        if (height < 2 || height > 4 || front == null || !front.getAxis().isHorizontal())
            throw new IllegalArgumentException("Invalid R009 layout");
        List<Cell> cells = new ArrayList<>(height * 9);
        for (int y = 0; y < height; y++) for (int z = -2; z <= 0; z++) for (int x = -1; x <= 1; x++) {
            Role role = y == 0 && z == 0 && x == 0 ? Role.FUEL
                : y == 0 && z == 0 && x == 1 ? Role.BELLOWS
                : y == height - 1 && z == -1 && x == -1 ? Role.OUTLET
                : y == height - 1 && z == 0 && x == 0 ? Role.MATERIAL
                : y == height - 1 && z == 0 && x == 1 ? Role.FLUX : null;
            Direction canonical = role == Role.OUTLET ? Direction.WEST : role == Role.FLUX ? Direction.UP : Direction.SOUTH;
            cells.add(new Cell(transform(new BlockPos(x, y, z), front, mirrored), role,
                transform(canonical, front, mirrored), x == 0 && z == -1 && y >= 2));
        }
        return new Layout(height, front, mirrored, cells);
    }
    public static BlockPos transform(BlockPos canonical, Direction front, boolean mirrored) {
        int x = mirrored ? -canonical.getX() : canonical.getX(), z = canonical.getZ();
        return switch (front) {
            case SOUTH -> new BlockPos(x, canonical.getY(), z);
            case WEST -> new BlockPos(-z, canonical.getY(), x);
            case NORTH -> new BlockPos(-x, canonical.getY(), -z);
            case EAST -> new BlockPos(z, canonical.getY(), -x);
            default -> throw new IllegalArgumentException("Horizontal front required");
        };
    }
    public static Direction transform(Direction canonical, Direction front, boolean mirrored) {
        if (!canonical.getAxis().isHorizontal()) return canonical;
        BlockPos vector = transform(new BlockPos(canonical.getStepX(), 0, canonical.getStepZ()), front, mirrored);
        for (Direction direction : Direction.Plane.HORIZONTAL)
            if (direction.getStepX() == vector.getX() && direction.getStepZ() == vector.getZ()) return direction;
        throw new IllegalArgumentException("Transformed direction is not a horizontal unit vector");
    }
    /** Ownership callback must verify the sole fuel ledger and its assembly generation. */
    public static Assessment inspect(Level level, BlockPos fuel, Layout layout, Predicate<BlockPos> ownedMember) {
        Objects.requireNonNull(ownedMember);
        AABB box = layout.bounds(fuel); var border = level.getWorldBorder();
        if (box.minY < level.getMinBuildHeight() || box.maxY > level.getMaxBuildHeight()
            || box.minX < border.getMinX() || box.maxX > border.getMaxX()
            || box.minZ < border.getMinZ() || box.maxZ > border.getMaxZ())
            return new Assessment(Reason.BOUNDARY, fuel, 0);
        int tankCells = 0, tankCandidates = layout.height() - 2;
        for (Cell cell : layout.cells()) {
            BlockPos pos = layout.at(fuel, cell);
            if (!level.hasChunkAt(pos)) return new Assessment(Reason.UNLOADED, pos, 0);
            BlockState state = level.getBlockState(pos);
            if (cell.role() == null || cell.role() == Role.OUTLET) {
                if (cell.tankCandidate() && CastingRegistry.id("casting_tank").equals(ForgeRegistries.BLOCKS.getKey(state.getBlock()))) {
                    if (!ownedMember.test(pos)) return new Assessment(Reason.OWNERSHIP, pos, 0);
                    tankCells++;
                } else if (!state.is(Blocks.DEEPSLATE_BRICKS)) return new Assessment(Reason.INCOMPLETE, pos, 0);
                continue;
            }
            if (!cell.role().id.equals(ForgeRegistries.BLOCKS.getKey(state.getBlock())))
                return new Assessment(Reason.INCOMPLETE, pos, 0);
            Direction facing = state.hasProperty(BlockStateProperties.FACING) ? state.getValue(BlockStateProperties.FACING)
                : state.hasProperty(BlockStateProperties.HORIZONTAL_FACING) ? state.getValue(BlockStateProperties.HORIZONTAL_FACING) : null;
            if (facing != cell.facing()) return new Assessment(Reason.FACING, pos, 0);
            if (!ownedMember.test(pos)) return new Assessment(Reason.OWNERSHIP, pos, 0);
        }
        if (tankCells != 0 && tankCells != tankCandidates) return new Assessment(Reason.PARTIAL_TANK, fuel, 0);
        return new Assessment(Reason.READY, null, tankCells * 200);
    }
    private CastingStructureV009() {}
}
