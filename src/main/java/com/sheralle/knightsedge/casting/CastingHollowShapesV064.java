package com.sheralle.knightsedge.casting;

import java.util.EnumMap;
import java.util.Map;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Exact rotated hollow VoxelShapes for casting_table (empty / spearhead mold / gehead mold),
 * stoneplate_workbench, standalone casting_tank, and all casting_pipe (IN, OUT) channels/tubes.
 * Matches authored model coordinates pixel-for-pixel so shrunk entities can enter every hollow cavity.
 */
public final class CastingHollowShapesV064 {
    private static final Map<Direction, VoxelShape> BENCH = new EnumMap<>(Direction.class);
    private static final Map<Direction, VoxelShape> TABLE_EMPTY = new EnumMap<>(Direction.class);
    private static final Map<Direction, VoxelShape> TABLE_SPEAR_MOLD = new EnumMap<>(Direction.class);
    private static final Map<Direction, VoxelShape> TABLE_GE_MOLD = new EnumMap<>(Direction.class);
    private static final VoxelShape[][] PIPES = new VoxelShape[6][6];
    private static final VoxelShape TANK_HOLLOW;

    private static final ResourceLocation GEHEAD_ID = CastingRegistry.id("gehead");

    static {
        // Workbench (stoneplate_workbench.json): 2 legs + tabletop (open space underneath!).
        double[][] benchBoxes = {
                {1, 0, 2, 5, 9, 14},
                {11, 0, 2, 15, 9, 14},
                {1, 9, 1, 15, 11.8, 15},
                {3, 11.8, 3, 13, 12, 13},
                {1, 11.8, 1, 15, 12, 3},
                {1, 11.8, 13, 15, 12, 15},
                {1, 11.8, 3, 3, 12, 13},
                {13, 11.8, 3, 15, 12, 13},
        };
        // Empty casting table (casting_table.json): 4 legs + tray floor + 4 hollow rim walls + pour lip.
        double[][] tableEmptyBoxes = {
                {1, 0, 1, 4, 10, 4},
                {1, 0, 12, 4, 10, 15},
                {12, 0, 1, 15, 10, 4},
                {12, 0, 12, 15, 10, 15},
                {1, 10, 1, 15, 10.8, 15},
                {2.5, 10.8, 1.6, 13.5, 11.0, 14.4},
                {1, 11, 1, 2, 12, 15},
                {14, 11, 1, 15, 12, 15},
                {2, 11, 1, 14, 12, 1.5},
                {2, 11, 14.5, 6, 12, 15},
                {10, 11, 14.5, 14, 12, 15},
                {6, 11, 14, 10, 12, 16},
        };
        // Spearhead mold walls (multiblock-geometry.json mold200 - TABLE_ORIGIN [-16, 0, 16]):
        // Leaves hollow groove X=[6.65..9.35], Y=[12.0..16.6], Z=[1.125..14.875] completely enterable!
        double[][] spearMoldBoxes = {
                {2, 11.5, 1.5, 14, 12.0, 14.0},
                {1, 12, 1, 6.65, 16.6, 15},
                {9.35, 12, 1, 15, 16.6, 15},
                {6.65, 12, 1, 9.35, 16.6, 1.125},
                {6.65, 12, 14.875, 9.35, 16.6, 15},
        };
        // Dedicated gehead mold walls (mold_gehead.json shifted by moldInsertion (0, 11.5, 0.625)):
        // Leaves curved gehead blade groove completely hollow & enterable!
        double[][] geMoldBoxes = {
                {1.0, 12.0, 1.0, 15.0, 12.3, 15.0},
                {1.0, 11.5, 1.0, 15.0, 12.0, 1.5},
                {1.0, 11.5, 14.5, 15.0, 12.0, 15.0},
                {1.0, 11.5, 1.5, 2.0, 12.0, 14.5},
                {14.0, 11.5, 1.5, 15.0, 12.0, 14.5},
                {1.0, 12.3, 1.0, 15.0, 16.6, 5.0},
                {1.0, 12.3, 5.0, 2.5, 16.6, 15.0},
                {13.5, 12.3, 5.0, 15.0, 16.6, 15.0},
                {2.5, 12.3, 6.0, 4.0, 16.6, 15.0},
                {13.0, 12.3, 6.0, 13.5, 16.6, 15.0},
                {4.0, 12.3, 6.5, 6.5, 16.6, 15.0},
                {10.0, 12.3, 6.5, 13.0, 16.6, 15.0},
                {6.5, 12.3, 7.0, 7.5, 16.6, 15.0},
                {7.5, 12.3, 7.5, 8.0, 16.6, 15.0},
                {8.0, 12.3, 8.0, 8.5, 16.6, 15.0},
                {8.5, 12.3, 9.0, 9.0, 16.6, 15.0},
                {9.0, 12.3, 11.0, 10.0, 16.6, 15.0},
        };

        for (Direction f : Direction.Plane.HORIZONTAL) {
            BENCH.put(f, unionRotated(benchBoxes, f));
            VoxelShape empty = unionRotated(tableEmptyBoxes, f);
            TABLE_EMPTY.put(f, empty);
            TABLE_SPEAR_MOLD.put(f, Shapes.or(empty, unionRotated(spearMoldBoxes, f)));
            TABLE_GE_MOLD.put(f, Shapes.or(empty, unionRotated(geMoldBoxes, f)));
        }

        // Standalone casting_tank (matches tank_item outer [1.5, 0, 2.5] -> [14.5, 15, 13.5] with 0.5 px hollow walls!).
        TANK_HOLLOW = Shapes.or(
                Block.box(1.5, 0, 2.5, 14.5, 0.5, 13.5),
                Block.box(1.5, 14.5, 2.5, 14.5, 15.0, 13.5),
                Block.box(1.5, 0.5, 2.5, 14.5, 14.5, 3.0),
                Block.box(1.5, 0.5, 13.0, 14.5, 14.5, 13.5),
                Block.box(1.5, 0.5, 3.0, 2.0, 14.5, 13.0),
                Block.box(14.0, 0.5, 3.0, 14.5, 14.5, 13.0)
        );

        // All hollow pipe (IN, OUT) shapes matching casting_pipe_*.json U-channels and vertical tubes.
        for (Direction in : Direction.values()) {
            for (Direction out : Direction.values()) {
                PIPES[in.ordinal()][out.ordinal()] = buildHollowPipe(in, out);
            }
        }
    }

    public static VoxelShape bench(Direction facing) {
        return BENCH.getOrDefault(facing, BENCH.get(Direction.SOUTH));
    }

    public static VoxelShape table(Direction facing, ResourceLocation moldType) {
        if (moldType == null) return TABLE_EMPTY.getOrDefault(facing, TABLE_EMPTY.get(Direction.SOUTH));
        if (GEHEAD_ID.equals(moldType)) return TABLE_GE_MOLD.getOrDefault(facing, TABLE_GE_MOLD.get(Direction.SOUTH));
        return TABLE_SPEAR_MOLD.getOrDefault(facing, TABLE_SPEAR_MOLD.get(Direction.SOUTH));
    }

    public static VoxelShape tankHollow() {
        return TANK_HOLLOW;
    }

    public static VoxelShape pipe(Direction in, Direction out) {
        return PIPES[in.ordinal()][out.ordinal()];
    }

    private static VoxelShape buildHollowPipe(Direction in, Direction out) {
        boolean vertical = in == Direction.UP || out == Direction.DOWN;
        if (in == Direction.UP && out == Direction.DOWN) {
            // Pure vertical hollow square tube: X/Z=[7..9] bore is completely open (2x2 px = 0.125x0.125 blocks)!
            return Shapes.or(
                    Block.box(6, 0, 6, 7, 16, 10),
                    Block.box(9, 0, 6, 10, 16, 10),
                    Block.box(7, 0, 6, 9, 16, 7),
                    Block.box(7, 0, 9, 9, 16, 10)
            );
        }
        VoxelShape s = Shapes.empty();
        // Open center U-floor unless dropping straight DOWN through the bottom.
        if (out != Direction.DOWN) {
            s = Shapes.or(s, Block.box(6, 0, 6, 10, 1, 10));
        }
        for (Direction side : new Direction[]{in, out}) {
            switch (side) {
                case NORTH -> s = Shapes.or(s, pipeArmNorth());
                case SOUTH -> s = Shapes.or(s, pipeArmSouth());
                case WEST -> s = Shapes.or(s, pipeArmWest());
                case EAST -> s = Shapes.or(s, pipeArmEast());
                case UP -> s = Shapes.or(s, Shapes.or(
                        Block.box(6, 4, 6, 7, 16, 10),
                        Block.box(9, 4, 6, 10, 16, 10),
                        Block.box(7, 4, 6, 9, 16, 7),
                        Block.box(7, 4, 9, 9, 16, 10)
                ));
                case DOWN -> s = Shapes.or(s, Shapes.or(
                        Block.box(6, 0, 6, 7, 4, 10),
                        Block.box(9, 0, 6, 10, 4, 10),
                        Block.box(7, 0, 6, 9, 4, 7),
                        Block.box(7, 0, 9, 9, 4, 10)
                ));
            }
        }
        // Close unused center-junction side walls (except directions occupied by in/out).
        if (in != Direction.NORTH && out != Direction.NORTH) s = Shapes.or(s, Block.box(7, 1, 6, 9, 4, 7));
        if (in != Direction.SOUTH && out != Direction.SOUTH) s = Shapes.or(s, Block.box(7, 1, 9, 9, 4, 10));
        if (in != Direction.WEST && out != Direction.WEST) s = Shapes.or(s, Block.box(6, 1, 7, 7, 4, 9));
        if (in != Direction.EAST && out != Direction.EAST) s = Shapes.or(s, Block.box(9, 1, 7, 10, 4, 9));
        if (vertical) {
            // Keep corner posts at y=[1..4] so walls meet cleanly around the open bore.
            s = Shapes.or(s,
                    Block.box(6, 1, 6, 7, 4, 7), Block.box(9, 1, 6, 10, 4, 7),
                    Block.box(6, 1, 9, 7, 4, 10), Block.box(9, 1, 9, 10, 4, 10));
        }
        return s.optimize();
    }

    private static VoxelShape pipeArmNorth() {
        return Shapes.or(
                Block.box(6, 0, 0, 10, 1, 7),
                Block.box(6, 1, 0, 7, 4, 7),
                Block.box(9, 1, 0, 10, 4, 7)
        );
    }

    private static VoxelShape pipeArmSouth() {
        return Shapes.or(
                Block.box(6, 0, 9, 10, 1, 16),
                Block.box(6, 1, 9, 7, 4, 16),
                Block.box(9, 1, 9, 10, 4, 16)
        );
    }

    private static VoxelShape pipeArmWest() {
        return Shapes.or(
                Block.box(0, 0, 6, 7, 1, 10),
                Block.box(0, 1, 6, 7, 4, 7),
                Block.box(0, 1, 9, 7, 4, 10)
        );
    }

    private static VoxelShape pipeArmEast() {
        return Shapes.or(
                Block.box(9, 0, 6, 16, 1, 10),
                Block.box(9, 1, 6, 16, 4, 7),
                Block.box(9, 1, 9, 16, 4, 10)
        );
    }

    private static VoxelShape unionRotated(double[][] boxes, Direction facing) {
        // Matches CastingRenderGeometry.facing: rotateY(-angle) around (8,8), where SOUTH=0, WEST=90, NORTH=180, EAST=270.
        VoxelShape shape = Shapes.empty();
        for (double[] b : boxes) {
            double x0 = b[0], y0 = b[1], z0 = b[2], x1 = b[3], y1 = b[4], z1 = b[5];
            double[] r = switch (facing) {
                case SOUTH -> new double[]{x0, y0, z0, x1, y1, z1};
                case NORTH -> new double[]{16 - x1, y0, 16 - z1, 16 - x0, y1, 16 - z0};
                case WEST -> new double[]{16 - z1, y0, x0, 16 - z0, y1, x1};
                case EAST -> new double[]{z0, y0, 16 - x1, z1, y1, 16 - x0};
                default -> new double[]{x0, y0, z0, x1, y1, z1};
            };
            shape = Shapes.or(shape, Block.box(r[0], r[1], r[2], r[3], r[4], r[5]));
        }
        return shape.optimize();
    }

    private CastingHollowShapesV064() {}
}
