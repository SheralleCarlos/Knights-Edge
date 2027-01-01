package com.sheralle.knightsedge.client.casting;

import java.util.*;
import java.util.function.Function;
import net.minecraft.client.renderer.FaceInfo;
import net.minecraft.client.renderer.block.model.*;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.client.resources.model.Material;
import net.minecraft.client.resources.model.SimpleBakedModel;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import org.joml.Vector3f;

/**
 * Purely cosmetic, zero-collision industrial dark-smelter exterior architecture (v32),
 * baked directly into the existing formed furnace "fixed" quad bank (0 extra DrawCalls,
 * zero element-count JSON limit, zero collision or SHA-locked JSON edits).
 *
 * Canonical multiblock model units: [0..48, 0..16*H, 0..48], origin = (16, 0, 32),
 * front = south (+Z), outlet = west (x=0), manometer = SW corner.
 */
final class CastingFurnaceTrimV009 {
    static final ResourceLocation WALNUT_SPRITE = new ResourceLocation("knights_edge", "block/casting/trim_bellows_walnut");

    private enum Mat {
        IRON("block/casting/trim_forged_iron"),
        STEEL("block/casting/trim_steel_plate"),
        BRONZE("block/casting/trim_aged_bronze"),
        STONE("block/casting/trim_cast_stone"),
        LOUVER("block/casting/trim_exhaust_louver"),
        HATCH("block/casting/trim_hatch_plate");

        final ResourceLocation id;
        Mat(String path) { this.id = new ResourceLocation("knights_edge", path); }
    }

    private enum UV {
        TILE,   // World-density tiling (16 model units = 1 texture tile)
        STRIP,  // Interior band avoiding harsh outer border pixels on thin straps
        FIT     // Full [0..1] stretch per face (louvers, hatches, plates, rivet caps)
    }

    private record Part(double x0, double y0, double z0, double x1, double y1, double z1, Mat mat, UV uv) {}

    static List<BakedQuad> bakeQuads(
            int height,
            boolean tank,
            Direction front,
            boolean mirror,
            Function<Material, TextureAtlasSprite> sprites) {
        List<Part> parts = new ArrayList<>(256);
        double top = 16.0 * height;
        boolean hasTank = tank && height > 2;

        addCornerPiers(parts, height, top);
        addBasePlinth(parts);
        addRoofCorniceAndParapet(parts, top);
        addTierTensionBands(parts, height, hasTank);
        addPilastersAndWallAnchors(parts, height, top);
        addFrontFocalDetails(parts, height, top);
        addFuelHearthAndDialHood(parts);
        addMaterialChuteHood(parts, top);
        addBellowsArmorFrame(parts);
        addManometerCage(parts, height, top);
        addRoofStructures(parts, top);
        addOutletFlanges(parts, top, hasTank);

        EnumMap<Mat, TextureAtlasSprite> resolved = new EnumMap<>(Mat.class);
        for (Mat m : Mat.values()) {
            resolved.put(m, sprites.apply(new Material(TextureAtlas.LOCATION_BLOCKS, m.id)));
        }

        SimpleBakedModel.Builder builder = new SimpleBakedModel.Builder(
                true, true, true, ItemTransforms.NO_TRANSFORMS, ItemOverrides.EMPTY)
                .particle(resolved.get(Mat.IRON));
        for (Part p : parts) {
            emitPart(builder, p, resolved.get(p.mat()));
        }
        var built = builder.build();
        List<BakedQuad> raw = new ArrayList<>(built.getQuads(null, null, net.minecraft.util.RandomSource.create(0)));
        List<BakedQuad> out = new ArrayList<>(raw.size());
        for (BakedQuad q : raw) {
            out.add(CastingFurnaceModelsV009.transform(q, front, mirror));
        }
        return out;
    }

    /** Heavy stepped forged-iron corner piers with flared plinth shoes, miter steel edges, seam gussets & crown corbels. */
    private static void addCornerPiers(List<Part> out, int height, double top) {
        double e = 0.08;
        double cp = 1.08;  // main column protrusion
        double cw = 2.45;  // wrap along each wall
        double sp = 1.24;  // crisp outer steel ridge highlight
        double sw = 0.62;

        // Main corner shafts (SE south wrap keeps clear of bellows x<=45.0).
        // NW
        box(out, -cp, 0, -cp, cw, top, e, Mat.IRON, UV.TILE);
        box(out, -cp, 0, e, e, top, cw, Mat.IRON, UV.TILE);
        box(out, -sp, 1.8, -sp, -cp + sw, top - 1.8, -cp + sw, Mat.STEEL, UV.STRIP);
        // NE
        box(out, 48 - cw, 0, -cp, 48 + cp, top, e, Mat.IRON, UV.TILE);
        box(out, 48 - e, 0, e, 48 + cp, top, cw, Mat.IRON, UV.TILE);
        box(out, 48 + cp - sw, 1.8, -sp, 48 + sp, top - 1.8, -cp + sw, Mat.STEEL, UV.STRIP);
        // SE
        box(out, 48 - cw, 0, 48 - e, 48 + cp, top, 48 + cp, Mat.IRON, UV.TILE);
        box(out, 48 - e, 0, 48 - cw, 48 + cp, top, 48 - e, Mat.IRON, UV.TILE);
        box(out, 48 + cp - sw, 1.8, 48 + cp - sw, 48 + sp, top - 1.8, 48 + sp, Mat.STEEL, UV.STRIP);
        // SW
        box(out, -cp, 0, 48 - e, cw, top, 48 + cp, Mat.IRON, UV.TILE);
        box(out, -cp, 0, 48 - cw, e, top, 48 - e, Mat.IRON, UV.TILE);
        box(out, -sp, 1.8, 48 + cp - sw, -cp + sw, top - 1.8, 48 + sp, Mat.STEEL, UV.STRIP);

        // Flared cast-stone foundation corner shoes (y=0..4.15; SE south stops at x=45.05 above y=2.9 to clear bellows!).
        double f1p = 1.92, f1w = 3.35, f2p = 1.48, f2w = 2.85;
        cornerWrap(out, 0, 2.05, f1p, f1w, 3.35, Mat.STONE, UV.TILE);
        cornerWrap(out, 2.05, 3.85, f2p, f2w, 2.85, Mat.IRON, UV.STRIP);
        cornerWrap(out, 3.85, 4.30, f2p + 0.14, f2w + 0.10, 2.90, Mat.STEEL, UV.STRIP);
        // Corner anchor bronze studs
        cornerRivets(out, 2.95, f2p + 0.12, 2.85);

        // Heavy bolted gusset tie-collars at every intermediate block seam (y = 16*k)
        for (int k = 1; k < height; k++) {
            double y = 16.0 * k;
            cornerWrap(out, y - 1.35, y + 1.35, 1.52, 3.15, 2.95, Mat.IRON, UV.STRIP);
            cornerWrap(out, y - 1.55, y - 1.25, 1.66, 3.25, 2.95, Mat.STEEL, UV.STRIP);
            cornerWrap(out, y + 1.25, y + 1.55, 1.66, 3.25, 2.95, Mat.STEEL, UV.STRIP);
            // Burnished bronze center seam pin bosses at outer corners
            cornerRivets(out, y, 1.64, 2.95);
        }

        // Flared corbel capitals right underneath the overhanging roof cornice
        cornerWrap(out, top - 4.15, top - 3.30, 1.38, 2.95, 2.85, Mat.STONE, UV.TILE);
        cornerWrap(out, top - 3.30, top - 1.95, 1.68, 3.25, 2.95, Mat.IRON, UV.STRIP);
        cornerWrap(out, top - 1.95, top, 1.98, 3.55, 3.25, Mat.IRON, UV.TILE);
        cornerRivets(out, top - 1.0, 2.08, 3.25);
    }

    private static void cornerWrap(List<Part> out, double y0, double y1, double p, double w, double seSouthW, Mat mat, UV uv) {
        double e = 0.08;
        // NW
        box(out, -p, y0, -p, w, y1, e, mat, uv);
        box(out, -p, y0, e, e, y1, w, mat, uv);
        // NE
        box(out, 48 - w, y0, -p, 48 + p, y1, e, mat, uv);
        box(out, 48 - e, y0, e, 48 + p, y1, w, mat, uv);
        // SE (respect bellows at x<=45.0 when y is in [2.9..12.1])
        double sw = (y1 > 2.9 && y0 < 12.1) ? seSouthW : w;
        box(out, 48 - sw, y0, 48 - e, 48 + p, y1, 48 + p, mat, uv);
        box(out, 48 - e, y0, 48 - w, 48 + p, y1, 48 - e, mat, uv);
        // SW
        box(out, -p, y0, 48 - e, w, y1, 48 + p, mat, uv);
        box(out, -p, y0, 48 - w, e, y1, 48 - e, mat, uv);
    }

    private static void cornerRivets(List<Part> out, double y, double p, double seSouthW) {
        double r = 0.34;
        // Diagonal outer miter bronze bolt bosses on all 4 corners
        box(out, -p - 0.14, y - r, -p - 0.14, 0.05, y + r, 0.05, Mat.BRONZE, UV.FIT);
        box(out, 47.95, y - r, -p - 0.14, 48 + p + 0.14, y + r, 0.05, Mat.BRONZE, UV.FIT);
        box(out, 47.95, y - r, 47.95, 48 + p + 0.14, y + r, 48 + p + 0.14, Mat.BRONZE, UV.FIT);
        box(out, -p - 0.14, y - r, 47.95, 0.05, y + r, 48 + p + 0.14, Mat.BRONZE, UV.FIT);
        // Face-side studs tucked neatly onto each gusset face
        double inset = 1.65;
        double seInset = Math.min(inset, seSouthW - 0.55);
        stud(out, inset, y, -p, Direction.NORTH);
        stud(out, 48 - inset, y, -p, Direction.NORTH);
        stud(out, inset, y, 48 + p, Direction.SOUTH);
        stud(out, 48 - seInset, y, 48 + p, Direction.SOUTH);
        stud(out, -p, y, inset, Direction.WEST);
        stud(out, -p, y, 48 - inset, Direction.WEST);
        stud(out, 48 + p, y, inset, Direction.EAST);
        stud(out, 48 + p, y, 48 - inset, Direction.EAST);
    }

    /** Multi-tier foundry stone foundation plinth with iron sill and bronze anchor bolts. */
    private static void addBasePlinth(List<Part> out) {
        double e = 0.08;
        // Tier 1: Cast-stone heavy foundation curb (y=0..1.65)
        box(out, 3.35, 0, 48 - e, 44.65, 1.65, 48 + 1.48, Mat.STONE, UV.TILE);
        box(out, 3.35, 0, -1.48, 44.65, 1.65, e, Mat.STONE, UV.TILE);
        box(out, -1.48, 0, 3.35, e, 1.65, 44.65, Mat.STONE, UV.TILE);
        box(out, 48 - e, 0, 3.35, 48 + 1.48, 1.65, 44.65, Mat.STONE, UV.TILE);
        // Tier 2: Forged-iron sill beam (y=1.65..2.60)
        box(out, 2.85, 1.65, 48 - e, 45.15, 2.60, 48 + 1.08, Mat.IRON, UV.STRIP);
        box(out, 2.85, 1.65, -1.08, 45.15, 2.60, e, Mat.IRON, UV.STRIP);
        box(out, -1.08, 1.65, 2.85, e, 2.60, 45.15, Mat.IRON, UV.STRIP);
        box(out, 48 - e, 1.65, 2.85, 48 + 1.08, 2.60, 45.15, Mat.IRON, UV.STRIP);
        // Tier 3: Brushed-steel chamfer drip edge (skips beneath bellows x=[34.1..45.2], y>=3.0)
        box(out, 2.85, 2.60, 48 - e, 34.1, 3.05, 48 + 0.72, Mat.STEEL, UV.STRIP);
        box(out, 2.85, 2.60, -0.72, 45.15, 3.05, e, Mat.STEEL, UV.STRIP);
        box(out, -0.72, 2.60, 2.85, e, 3.05, 45.15, Mat.STEEL, UV.STRIP);
        box(out, 48 - e, 2.60, 2.85, 48 + 0.72, 3.05, 45.15, Mat.STEEL, UV.STRIP);
        // Anchor bronze studs along sill beam
        for (int pos : new int[]{8, 16, 24, 32, 40}) {
            stud(out, pos, 2.12, -1.08, Direction.NORTH);
            stud(out, 48 + 1.08, 2.12, pos, Direction.EAST);
            stud(out, -1.08, 2.12, pos, Direction.WEST);
            if (pos <= 14 || pos >= 34) stud(out, pos, 2.12, 48 + 1.08, Direction.SOUTH);
        }
    }

    /** Corbeled overhanging industrial cornice, bronze drip bead, and dark cast-stone roof parapet. */
    private static void addRoofCorniceAndParapet(List<Part> out, double top) {
        double e = 0.08;
        // Dentil corbel teeth under the cornice (strong architectural shadow rhythm!)
        double dy0 = top - 3.30, dy1 = top - 1.95, dp = 0.96, dw = 1.15;
        for (int pos = 7; pos <= 41; pos += 5) {
            // North (all clear)
            box(out, pos - dw, dy0, -dp, pos + dw, dy1, e, Mat.STONE, UV.FIT);
            // East (all clear)
            box(out, 48 - e, dy0, pos - dw, 48 + dp, dy1, pos + dw, Mat.STONE, UV.FIT);
            // West (clear manometer z=[35.8..44.2])
            if (pos < 35.0 || pos > 44.5) {
                box(out, -dp, dy0, pos - dw, e, dy1, pos + dw, Mat.STONE, UV.FIT);
            }
            // South (clear material chute x=[16.0..32.0] and manometer x=[3.8..12.2])
            if (pos > 12.8 && pos < 15.8 || pos > 32.2) {
                box(out, pos - dw, dy0, 48 - e, pos + dw, dy1, 48 + dp, Mat.STONE, UV.FIT);
            }
        }

        // Main overhanging forged-iron cornice fascia (south skips material chute x=[16.3..31.7])
        double cp = 1.38;
        box(out, 3.25, top - 1.95, -cp, 44.75, top, e, Mat.IRON, UV.TILE);
        box(out, -cp, top - 1.95, 3.25, e, top, 44.75, Mat.IRON, UV.TILE);
        box(out, 48 - e, top - 1.95, 3.25, 48 + cp, top, 44.75, Mat.IRON, UV.TILE);
        box(out, 3.25, top - 1.95, 48 - e, 16.3, top, 48 + cp, Mat.IRON, UV.TILE);
        box(out, 31.7, top - 1.95, 48 - e, 44.75, top, 48 + cp, Mat.IRON, UV.TILE);

        // Burnished bronze horizontal cornice trim bead
        double bp = 1.62;
        box(out, 3.25, top - 1.18, -bp, 44.75, top - 0.72, -cp + 0.08, Mat.BRONZE, UV.STRIP);
        box(out, -bp, top - 1.18, 3.25, -cp + 0.08, top - 0.72, 44.75, Mat.BRONZE, UV.STRIP);
        box(out, 48 + cp - 0.08, top - 1.18, 3.25, 48 + bp, top - 0.72, 44.75, Mat.BRONZE, UV.STRIP);
        box(out, 3.25, top - 1.18, 48 + cp - 0.08, 16.3, top - 0.72, 48 + bp, Mat.BRONZE, UV.STRIP);
        box(out, 31.7, top - 1.18, 48 + cp - 0.08, 44.75, top - 0.72, 48 + bp, Mat.BRONZE, UV.STRIP);

        // Stepped roof parapet curb strictly within outer 2.15px (south opens cleanly for material chute [16.5..31.5])
        double rp = 1.56, rw = 2.15, rh = 1.28, capH = 0.34;
        box(out, -rp, top - 0.04, -rp, 48 + rp, top + rh, rw, Mat.STONE, UV.TILE);
        box(out, -rp, top - 0.04, rw, rw, top + rh, 48 - rw, Mat.STONE, UV.TILE);
        box(out, 48 - rw, top - 0.04, rw, 48 + rp, top + rh, 48 - rw, Mat.STONE, UV.TILE);
        box(out, -rp, top - 0.04, 48 - rw, 16.4, top + rh, 48 + rp, Mat.STONE, UV.TILE);
        box(out, 31.6, top - 0.04, 48 - rw, 48 + rp, top + rh, 48 + rp, Mat.STONE, UV.TILE);
        // Steel parapet coping cap (slight proud drip overhang)
        double kp = 1.76, kw = 2.30;
        box(out, -kp, top + rh, -kp, 48 + kp, top + rh + capH, kw, Mat.STEEL, UV.TILE);
        box(out, -kp, top + rh, kw, kw, top + rh + capH, 48 - kw, Mat.STEEL, UV.TILE);
        box(out, 48 - kw, top + rh, kw, 48 + kp, top + rh + capH, 48 - kw, Mat.STEEL, UV.TILE);
        box(out, -kp, top + rh, 48 - kw, 16.5, top + rh + capH, 48 + kp, Mat.STEEL, UV.TILE);
        box(out, 31.5, top + rh, 48 - kw, 48 + kp, top + rh + capH, 48 + kp, Mat.STEEL, UV.TILE);

        // Stepped turret-cap corner merlons with subtle bronze finial bosses (breaks flat cube top silhouette!)
        double my0 = top + rh + capH, my1 = my0 + 0.66, ms = 3.20, mp = 1.88;
        for (double cx : new double[]{-mp, 48 + mp - ms}) {
            double bx = cx < 0 ? cx : 48 + mp - ms;
            double bx1 = cx < 0 ? -mp + ms : 48 + mp;
            for (double cz : new double[]{-mp, 48 + mp - ms}) {
                double bz = cz < 0 ? cz : 48 + mp - ms;
                double bz1 = cz < 0 ? -mp + ms : 48 + mp;
                box(out, bx, my0, bz, bx1, my1, bz1, Mat.STONE, UV.FIT);
                box(out, bx - 0.12, my1, bz - 0.12, bx1 + 0.12, my1 + 0.24, bz1 + 0.12, Mat.STEEL, UV.FIT);
                double mx = (bx + bx1) * 0.5, mz = (bz + bz1) * 0.5;
                box(out, mx - 0.42, my1 + 0.24, mz - 0.42, mx + 0.42, my1 + 0.50, mz + 0.42, Mat.BRONZE, UV.FIT);
            }
        }
    }

    /** Heavy horizontal wrought-iron tension bands with steel buckle plates and bronze rivets at every y=16*k seam. */
    private static void addTierTensionBands(List<Part> out, int height, boolean hasTank) {
        double p = 0.86, e = 0.08;
        for (int k = 1; k < height; k++) {
            double y0 = 16.0 * k - 0.85, y1 = 16.0 * k + 0.85;
            double ym = 16.0 * k;

            // North & East continuous
            box(out, 3.15, y0, -p, 44.85, y1, e, Mat.IRON, UV.STRIP);
            box(out, 48 - e, y0, 3.15, 48 + p, y1, 44.85, Mat.IRON, UV.STRIP);
            for (int pos : new int[]{8, 24, 40}) {
                buckle(out, pos, ym, -p, Direction.NORTH);
                buckle(out, 48 + p, ym, pos, Direction.EAST);
            }

            // South: k=1 skips dial [18.5..29.5]; k>=2 skips manometer [3.9..12.1]
            if (k == 1) {
                box(out, 3.15, y0, 48 - e, 18.5, y1, 48 + p, Mat.IRON, UV.STRIP);
                box(out, 29.5, y0, 48 - e, 45.10, y1, 48 + p, Mat.IRON, UV.STRIP);
                buckle(out, 10.5, ym, 48 + p, Direction.SOUTH);
                buckle(out, 37.5, ym, 48 + p, Direction.SOUTH);
            } else {
                box(out, 3.15, y0, 48 - e, 3.95, y1, 48 + p, Mat.IRON, UV.STRIP);
                box(out, 12.05, y0, 48 - e, 45.10, y1, 48 + p, Mat.IRON, UV.STRIP);
                buckle(out, 24.0, ym, 48 + p, Direction.SOUTH);
                buckle(out, 38.0, ym, 48 + p, Direction.SOUTH);
            }

            // West: k>=2 skips manometer [35.9..44.1]; k==2 && hasTank skips low tank outlet [21.0..27.0]
            if (k == 1) {
                box(out, -p, y0, 3.15, e, y1, 44.85, Mat.IRON, UV.STRIP);
                buckle(out, -p, ym, 24.0, Direction.WEST);
                buckle(out, -p, ym, 36.0, Direction.WEST);
            } else if (k == 2 && hasTank) {
                box(out, -p, y0, 3.15, e, y1, 21.0, Mat.IRON, UV.STRIP);
                box(out, -p, y0, 27.0, e, y1, 35.95, Mat.IRON, UV.STRIP);
                box(out, -p, y0, 44.05, e, y1, 44.85, Mat.IRON, UV.STRIP);
                buckle(out, -p, ym, 10.0, Direction.WEST);
                buckle(out, -p, ym, 31.5, Direction.WEST);
            } else {
                box(out, -p, y0, 3.15, e, y1, 35.95, Mat.IRON, UV.STRIP);
                box(out, -p, y0, 44.05, e, y1, 44.85, Mat.IRON, UV.STRIP);
                buckle(out, -p, ym, 10.0, Direction.WEST);
                buckle(out, -p, ym, 24.0, Direction.WEST);
            }
        }
    }

    /** Vertical buttress pilasters with flared plinth feet + hierarchical center crests vs minimal flank tie-bars. */
    private static void addPilastersAndWallAnchors(List<Part> out, int height, double top) {
        double e = 0.08;
        double yBot = 3.05, yTop = top - 3.30;
        for (int pos : new int[]{16, 32}) {
            // North pilasters + heavy flared base foot (y=0..4.9)
            box(out, pos - 1.15, yBot, -0.88, pos + 1.15, yTop, e, Mat.STONE, UV.TILE);
            box(out, pos - 1.75, 0.0, -1.68, pos + 1.75, 2.25, e, Mat.STONE, UV.FIT);
            box(out, pos - 1.48, 2.25, -1.36, pos + 1.48, 4.65, e, Mat.IRON, UV.STRIP);
            box(out, pos - 1.30, yTop - 0.9, -1.10, pos + 1.30, yTop, e, Mat.IRON, UV.FIT);
            // East pilasters + heavy flared base foot
            box(out, 48 - e, yBot, pos - 1.15, 48 + 0.88, yTop, pos + 1.15, Mat.STONE, UV.TILE);
            box(out, 48 - e, 0.0, pos - 1.75, 48 + 1.68, 2.25, pos + 1.75, Mat.STONE, UV.FIT);
            box(out, 48 - e, 2.25, pos - 1.48, 48 + 1.36, 4.65, pos + 1.48, Mat.IRON, UV.STRIP);
            box(out, 48 - e, yTop - 0.9, pos - 1.30, 48 + 1.10, yTop, pos + 1.30, Mat.IRON, UV.FIT);
            // Steel collar tie-plates at every seam across pilasters
            for (int k = 1; k < height; k++) {
                double y = 16.0 * k;
                box(out, pos - 1.35, y - 1.15, -1.12, pos + 1.35, y + 1.15, e, Mat.STEEL, UV.FIT);
                stud(out, pos, y, -1.12, Direction.NORTH);
                box(out, 48 - e, y - 1.15, pos - 1.35, 48 + 1.12, y + 1.15, pos + 1.35, Mat.STEEL, UV.FIT);
                stud(out, 48 + 1.12, y, pos, Direction.EAST);
            }
        }
        // West pilaster at z=16 (thin 0.72px so adjacent optional_valve_module stays 100% clear)
        box(out, -0.72, yBot, 14.9, e, yTop, 17.1, Mat.STONE, UV.TILE);
        box(out, -1.35, 0.0, 14.4, e, 2.15, 17.6, Mat.STONE, UV.FIT);
        for (int k = 1; k < height; k++) {
            double y = 16.0 * k;
            box(out, -1.04, y - 1.15, 14.7, e, y + 1.15, 17.3, Mat.STEEL, UV.FIT);
            stud(out, -1.04, y, 16.0, Direction.WEST);
        }

        // Architectural hierarchy: bold riveted crest in center bay (24), restrained vertical tie-bars in flank bays (8, 40).
        for (int k = 0; k < height; k++) {
            double cy = 16.0 * k + 8.0;
            if (cy < 5.0 || cy > top - 5.0) continue;
            if (k >= 1) {
                foundryCrest(out, 24.0, cy, 0, Direction.NORTH);
                foundryCrest(out, 48, cy, 24.0, Direction.EAST);
                // West z=8 stays calm & clean (minimal tie-bar above valve height).
                tieBar(out, 0, cy, 8.0, Direction.WEST);
            } else {
                // Ground tier: heavy understated forged tie-bars across North & East bays
                tieBar(out, 24.0, cy, 0, Direction.NORTH);
                tieBar(out, 48, cy, 24.0, Direction.EAST);
            }
            for (int pos : new int[]{8, 40}) {
                tieBar(out, pos, cy, 0, Direction.NORTH);
                tieBar(out, 48, cy, pos, Direction.EAST);
            }
        }
    }

    /** Eliminates empty mid-front slab on H3/H4 with centered foundry emblem plaques, chute drop brackets & flank tie-bars. */
    private static void addFrontFocalDetails(List<Part> out, int height, double top) {
        if (height <= 2) return;
        double e = 0.08;
        // Load-bearing stepped steel/iron drop-corbels flanking beneath the material chute loading apron
        double yChuteBot = top - 8.75 - 1.25;
        for (double cx : new double[]{17.05, 30.95}) {
            box(out, cx - 0.80, yChuteBot - 1.45, 48 - e, cx + 0.80, yChuteBot, 48 + 1.18, Mat.IRON, UV.FIT);
            box(out, cx - 0.58, yChuteBot - 2.65, 48 - e, cx + 0.58, yChuteBot - 1.45, 48 + 0.72, Mat.STEEL, UV.FIT);
            stud(out, cx, yChuteBot - 0.75, 48 + 1.18, Direction.SOUTH);
        }
        // Centered forged Foundry Crest Medallions filling bare mid-front masonry cleanly
        foundryCrest(out, 24.0, 24.0, 48, Direction.SOUTH);
        if (height >= 4) {
            foundryCrest(out, 24.0, 40.0, 48, Direction.SOUTH);
        }
        // Restrained flank tie-bars on right-hand front masonry bays (x=37.5, well clear of bellows & pier)
        for (int k = 1; k < height; k++) {
            double cy = 16.0 * k + 8.0;
            if (cy > top - 6.0) continue;
            tieBar(out, 37.5, cy, 48, Direction.SOUTH);
        }
    }

    /** Sculpted hearth arch, deep ash-tray apron, dark text-backdrop lintel, and Victorian dial brow hood. */
    private static void addFuelHearthAndDialHood(List<Part> out) {
        double e = 0.08;
        // Heavy stone/iron side cheek jambs framing fuel mouth [17.65..30.35, 4.7..10.5]
        box(out, 16.05, 3.05, 48 - e, 17.66, 11.45, 48 + 1.24, Mat.STONE, UV.TILE);
        box(out, 30.34, 3.05, 48 - e, 31.95, 11.45, 48 + 1.24, Mat.STONE, UV.TILE);
        // Inner forged-iron frame liner + proud steel trim lips
        box(out, 17.05, 4.55, 48 - e, 17.66, 10.60, 48 + 1.40, Mat.IRON, UV.STRIP);
        box(out, 30.34, 4.55, 48 - e, 30.95, 10.60, 48 + 1.40, Mat.IRON, UV.STRIP);
        // Bronze hinge bosses along outer cheeks
        for (double hy : new double[]{5.5, 9.6}) {
            stud(out, 16.85, hy, 48 + 1.24, Direction.SOUTH);
            stud(out, 31.15, hy, 48 + 1.24, Direction.SOUTH);
        }
        // Deep ash-tray hearth sill apron (y=3.05..4.70)
        box(out, 15.65, 3.05, 48 - e, 32.35, 4.45, 48 + 1.66, Mat.STONE, UV.TILE);
        box(out, 15.90, 4.45, 48 - e, 32.10, 4.72, 48 + 1.82, Mat.STEEL, UV.STRIP);
        // Side cheek curbs on ash tray
        box(out, 15.65, 4.45, 48 + 1.18, 16.40, 5.15, 48 + 1.82, Mat.IRON, UV.FIT);
        box(out, 31.60, 4.45, 48 + 1.18, 32.35, 5.15, 48 + 1.82, Mat.IRON, UV.FIT);

        // Dark flat lintel backing right behind "%.1f C" text (y=10.8, z=49.12). Max z=48.72 leaves 0.40px clean!
        box(out, 16.0, 10.50, 48 - e, 32.0, 11.72, 48 + 0.72, Mat.IRON, UV.STRIP);
        box(out, 16.2, 11.72, 48 - e, 31.8, 12.04, 48 + 0.56, Mat.STEEL, UV.STRIP);
        // Sculpted corbel brackets flanking text zone (x<=17.2 and x>=30.8)
        box(out, 15.35, 10.50, 48 - e, 17.25, 11.95, 48 + 1.38, Mat.IRON, UV.FIT);
        box(out, 30.75, 10.50, 48 - e, 32.65, 11.95, 48 + 1.38, Mat.IRON, UV.FIT);

        // Victorian arched dial brow hood strictly clearing needle & colored arc [20.03..27.97, 13.51..16.70]
        box(out, 19.60, 16.78, 48 - e, 28.40, 17.46, 48 + 0.94, Mat.IRON, UV.STRIP);
        box(out, 20.15, 17.46, 48 - e, 27.85, 17.78, 48 + 0.78, Mat.BRONZE, UV.STRIP);
        box(out, 19.12, 14.05, 48 - e, 19.86, 17.15, 48 + 0.66, Mat.IRON, UV.STRIP);
        box(out, 28.14, 14.05, 48 - e, 28.88, 17.15, 48 + 0.66, Mat.IRON, UV.STRIP);
        stud(out, 19.49, 17.12, 48 + 0.94, Direction.SOUTH);
        stud(out, 28.51, 17.12, 48 + 0.94, Direction.SOUTH);
    }

    /** Projecting industrial material charging chute hood [18..30, top-8.75..top-1.75] (grates stay 100% clear!). */
    private static void addMaterialChuteHood(List<Part> out, double top) {
        double yBot = top - 8.75, yTop = top - 1.75, e = 0.08;
        // Heavy cheek wings stepping proud outward
        box(out, 16.35, yBot - 0.95, 48 - e, 18.0, yTop + 0.95, 48 + 1.48, Mat.IRON, UV.TILE);
        box(out, 30.0, yBot - 0.95, 48 - e, 31.65, yTop + 0.95, 48 + 1.48, Mat.IRON, UV.TILE);
        box(out, 16.95, yBot - 0.25, 48 + 1.15, 17.95, yTop + 0.25, 48 + 1.66, Mat.STEEL, UV.STRIP);
        box(out, 30.05, yBot - 0.25, 48 + 1.15, 31.05, yTop + 0.25, 48 + 1.66, Mat.STEEL, UV.STRIP);
        // Projecting steel-rimmed bottom loading apron tray
        box(out, 16.25, yBot - 1.25, 48 - e, 31.75, yBot - 0.04, 48 + 1.76, Mat.IRON, UV.STRIP);
        box(out, 16.65, yBot - 0.42, 48 + 1.48, 31.35, yBot - 0.04, 48 + 1.98, Mat.STEEL, UV.STRIP);
        stud(out, 17.15, yBot - 0.65, 48 + 1.76, Direction.SOUTH);
        stud(out, 30.85, yBot - 0.65, 48 + 1.76, Direction.SOUTH);
        // Overhanging upper brow hood with bronze edge strip
        box(out, 16.15, yTop + 0.04, 48 - e, 31.85, top - 0.06, 48 + 1.62, Mat.IRON, UV.TILE);
        box(out, 16.45, yTop + 0.04, 48 + 1.45, 31.55, yTop + 0.48, 48 + 1.78, Mat.BRONZE, UV.STRIP);
    }

    /** Wrought-iron perimeter armor frame & corner-riveted straps wrapping the dark-walnut bellows [35..45, 3..12]. */
    private static void addBellowsArmorFrame(List<Part> out) {
        double e = 0.08, p = 1.00;
        box(out, 33.85, 2.08, 48 - e, 35.02, 12.92, 48 + p, Mat.IRON, UV.STRIP);
        box(out, 44.98, 2.08, 48 - e, 45.60, 12.92, 48 + p, Mat.IRON, UV.STRIP);
        box(out, 33.85, 2.08, 48 - e, 45.60, 3.00, 48 + p, Mat.IRON, UV.STRIP);
        box(out, 33.85, 12.00, 48 - e, 45.60, 12.92, 48 + p, Mat.IRON, UV.STRIP);
        // Steel corner gusset plates + bronze rivets around perimeter
        for (double gx : new double[]{34.02, 44.96}) {
            double gw = gx < 40 ? 0.85 : 0.62;
            for (double gy : new double[]{2.20, 12.05}) {
                box(out, gx, gy, 48 + p - 0.12, gx + gw, gy + 0.72, 48 + p + 0.14, Mat.STEEL, UV.FIT);
                stud(out, gx + gw * 0.5, gy + 0.36, 48 + p + 0.14, Direction.SOUTH);
            }
        }
        // Thin wrought-iron edge straps hugging the walnut planks (wiper [39.5..40.5] & grip [37..43] 100% clear)
        box(out, 35.02, 3.02, 47.95, 35.72, 11.98, 48 + 0.32, Mat.IRON, UV.STRIP);
        box(out, 44.28, 3.02, 47.95, 44.98, 11.98, 48 + 0.32, Mat.IRON, UV.STRIP);
        box(out, 35.72, 3.02, 47.95, 44.28, 3.68, 48 + 0.28, Mat.IRON, UV.STRIP);
        box(out, 35.72, 11.32, 47.95, 44.28, 11.98, 48 + 0.28, Mat.IRON, UV.STRIP);
        // Split inner stiffening straps flanking the center wiper/rod cleanly (x<=38.95 and x>=41.05)
        for (double ry : new double[]{4.65, 10.15}) {
            box(out, 35.72, ry, 47.95, 38.95, ry + 0.42, 48 + 0.24, Mat.STEEL, UV.STRIP);
            box(out, 41.05, ry, 47.95, 44.28, ry + 0.42, 48 + 0.24, Mat.STEEL, UV.STRIP);
        }
        for (double bx : new double[]{35.37, 44.63}) {
            for (double by : new double[]{3.35, 7.50, 11.65}) {
                stud(out, bx, by, 48 + 0.32, Direction.SOUTH);
            }
        }
    }

    /** Armored sight-glass cage flanking SW manometer windows (south x=[5..11], west z=[37..43], glass/ticks unobstructed!). */
    private static void addManometerCage(List<Part> out, int height, double top) {
        double y0 = 19.0, y1 = top - 3.5, p = 0.96, e = 0.08;
        // South window outer forged-iron frame
        box(out, 3.95, y0 - 0.95, 48 - e, 4.98, y1 + 0.95, 48 + p, Mat.IRON, UV.STRIP);
        box(out, 11.02, y0 - 0.95, 48 - e, 12.05, y1 + 0.95, 48 + p, Mat.IRON, UV.STRIP);
        box(out, 3.80, y0 - 1.15, 48 - e, 12.20, y0 - 0.02, 48 + 1.24, Mat.STEEL, UV.STRIP);
        box(out, 3.80, y1 + 0.02, 48 - e, 12.20, y1 + 1.15, 48 + 1.24, Mat.STEEL, UV.STRIP);
        stud(out, 4.46, y0 - 0.58, 48 + 1.24, Direction.SOUTH);
        stud(out, 11.54, y0 - 0.58, 48 + 1.24, Direction.SOUTH);
        stud(out, 4.46, y1 + 0.58, 48 + 1.24, Direction.SOUTH);
        stud(out, 11.54, y1 + 0.58, 48 + 1.24, Direction.SOUTH);
        // West window outer forged-iron frame
        box(out, -p, y0 - 0.95, 35.95, e, y1 + 0.95, 36.98, Mat.IRON, UV.STRIP);
        box(out, -p, y0 - 0.95, 43.02, e, y1 + 0.95, 44.05, Mat.IRON, UV.STRIP);
        box(out, -1.24, y0 - 1.15, 35.80, e, y0 - 0.02, 44.20, Mat.STEEL, UV.STRIP);
        box(out, -1.24, y1 + 0.02, 35.80, e, y1 + 1.15, 44.20, Mat.STEEL, UV.STRIP);
        stud(out, -1.24, y0 - 0.58, 36.46, Direction.WEST);
        stud(out, -1.24, y0 - 0.58, 43.54, Direction.WEST);
        stud(out, -1.24, y1 + 0.58, 36.46, Direction.WEST);
        stud(out, -1.24, y1 + 0.58, 43.54, Direction.WEST);
        // Flanking steel tie-lugs at intermediate block seams (outside glass/ticks!)
        for (int k = 2; k < height; k++) {
            double ym = 16.0 * k;
            if (ym <= y0 + 1.2 || ym >= y1 - 1.2) continue;
            box(out, 3.85, ym - 0.85, 48 + 0.15, 4.98, ym + 0.85, 48 + 1.16, Mat.STEEL, UV.FIT);
            box(out, 11.02, ym - 0.85, 48 + 0.15, 12.15, ym + 0.85, 48 + 1.16, Mat.STEEL, UV.FIT);
            stud(out, 4.42, ym, 48 + 1.16, Direction.SOUTH);
            stud(out, 11.58, ym, 48 + 1.16, Direction.SOUTH);
            box(out, -1.16, ym - 0.85, 35.85, -0.15, ym + 0.85, 36.98, Mat.STEEL, UV.FIT);
            box(out, -1.16, ym - 0.85, 43.02, -0.15, ym + 0.85, 44.15, Mat.STEEL, UV.FIT);
            stud(out, -1.16, ym, 36.42, Direction.WEST);
            stud(out, -1.16, ym, 43.58, Direction.WEST);
        }
    }

    /** Low louver exhaust crown, stepped bronze-rimmed flux hopper, flat bolted pump plate, inspection hatch & deck runners. */
    private static void addRoofStructures(List<Part> out, double top) {
        double e = 0.04;

        // 1) Low louvered open smoke-flue crown collar [36.5..43.5, 12.5..19.5] + open spark-arrestor perimeter ring
        double ew = 0.68, eh = 1.80;
        ring(out, 36.5, 12.5, 43.5, 19.5, ew, top - e, top + eh, Mat.LOUVER, UV.FIT);
        // Flared forged-iron top rim lip (north outer z=11.66, clear of pump cap collar south z=11.50)
        ring(out, 36.5 - 0.16, 12.5 - 0.16, 43.5 + 0.16, 19.5 + 0.16, 0.68, top + eh, top + eh + 0.42, Mat.IRON, UV.STRIP);
        // 4 slender corner stanchions supporting an OPEN perimeter heat-baffle ring (no solid cap, 100% open smoke path!)
        for (double cx : new double[]{36.02, 43.98}) {
            for (double cz : new double[]{12.02, 19.98}) {
                box(out, cx - 0.32, top + eh + 0.42, cz - 0.32, cx + 0.32, top + eh + 1.26, cz + 0.32, Mat.IRON, UV.FIT);
                box(out, cx - 0.36, top + eh + 1.54, cz - 0.36, cx + 0.36, top + eh + 1.78, cz + 0.36, Mat.BRONZE, UV.FIT);
            }
        }
        ring(out, 36.45, 12.45, 43.55, 19.55, 0.64, top + eh + 1.26, top + eh + 1.54, Mat.STEEL, UV.STRIP);

        // 2) Stepped flux hopper funnel collar [36..44, 36..44] with flared base skirt & warm bronze inner lip
        ring(out, 36.0, 36.0, 44.0, 44.0, 1.58, top - e, top + 0.42, Mat.STONE, UV.TILE);
        ring(out, 36.0, 36.0, 44.0, 44.0, 1.22, top + 0.42, top + 1.28, Mat.IRON, UV.TILE);
        ring(out, 36.0, 36.0, 44.0, 44.0, 0.68, top + 1.28, top + 1.66, Mat.BRONZE, UV.STRIP);
        for (double gx : new double[]{34.76, 44.0}) {
            for (double gz : new double[]{34.76, 44.0}) {
                box(out, gx, top - e, gz, gx + 1.24, top + 1.48, gz + 1.24, Mat.STEEL, UV.FIT);
            }
        }

        // 3) Flat bolted vacuum-pump extraction plate collar [37..43, 5..11] (stays flat, distinct from open flue)
        ring(out, 37.0, 5.0, 43.0, 11.0, 0.50, top - e, top + 0.36, Mat.STEEL, UV.STRIP);
        for (double bx : new double[]{36.68, 43.32}) {
            for (double bz : new double[]{4.68, 11.32}) {
                box(out, bx - 0.38, top - e, bz - 0.38, bx + 0.38, top + 0.42, bz + 0.38, Mat.IRON, UV.FIT);
                box(out, bx - 0.22, top + 0.42, bz - 0.22, bx + 0.22, top + 0.62, bz + 0.22, Mat.BRONZE, UV.FIT);
            }
        }

        // 4) Dedicated riveted double-seam iron inspection hatch in the open NW deck bay [10.6..23.4, 8.6..21.4]
        ring(out, 10.6, 8.6, 23.4, 21.4, 1.05, top - e, top + 0.46, Mat.IRON, UV.STRIP);
        box(out, 10.6, top - e, 8.6, 23.4, top + 0.30, 21.4, Mat.HATCH, UV.FIT);
        // Symmetrical dual bronze D-handles on left and right hatch doors + steel corner gussets
        for (double dx : new double[]{14.1, 19.3}) {
            box(out, dx - 0.36, top + 0.30, 13.7, dx + 0.36, top + 0.56, 16.3, Mat.STEEL, UV.FIT);
            box(out, dx - 0.24, top + 0.56, 14.0, dx + 0.24, top + 0.74, 16.0, Mat.BRONZE, UV.FIT);
        }
        for (double hx : new double[]{9.55, 22.95}) {
            for (double hz : new double[]{7.55, 20.95}) {
                box(out, hx, top + 0.46, hz, hx + 1.50, top + 0.58, hz + 1.50, Mat.STEEL, UV.FIT);
                box(out, hx + 0.50, top + 0.58, hz + 0.50, hx + 1.00, top + 0.76, hz + 1.00, Mat.BRONZE, UV.FIT);
            }
        }

        // 5) Flush roof deck iron runner straps aligning with the 3x3 block seams (strictly clearing all ports & hatch!)
        double rh = 0.20;
        box(out, 2.2, top - e, 15.35, 9.5, top + rh, 16.65, Mat.IRON, UV.STRIP);
        box(out, 24.5, top - e, 15.35, 35.1, top + rh, 16.65, Mat.IRON, UV.STRIP);
        box(out, 2.2, top - e, 31.35, 45.8, top + rh, 32.65, Mat.IRON, UV.STRIP);
        box(out, 15.35, top - e, 2.2, 16.65, top + rh, 7.5, Mat.IRON, UV.STRIP);
        box(out, 15.35, top - e, 22.5, 16.65, top + rh, 45.8, Mat.IRON, UV.STRIP);
        box(out, 31.35, top - e, 2.2, 32.65, top + rh, 45.8, Mat.IRON, UV.STRIP);
    }

    /** Heavy bolted west pouring outlet spout collar + bolted blind-flange lock plate on sealed upper port when tank is installed. */
    private static void addOutletFlanges(List<Part> out, double top, boolean hasTank) {
        double upperY0 = top - 12.5, upperY1 = top - 9.5;
        if (!hasTank) {
            outletCollar(out, upperY0, upperY1, 22.5, 25.5);
        } else {
            // Active tank outlet fixed at y=[31.5..34.5] on both H3+Tank and H4+Tank
            outletCollar(out, 31.5, 34.5, 22.5, 25.5);
            // Sealed old upper port blind-flange with steel cross-bars & bronze hex-bolts
            westRing(out, upperY0, upperY1, 22.5, 25.5, 0.95, 0.72, Mat.STEEL, UV.FIT);
            box(out, -0.44, upperY0 - 0.05, 22.45, 0.06, upperY1 + 0.05, 25.55, Mat.IRON, UV.FIT);
            box(out, -0.62, (upperY0 + upperY1) * 0.5 - 0.32, 22.15, -0.30, (upperY0 + upperY1) * 0.5 + 0.32, 25.85, Mat.STEEL, UV.STRIP);
            box(out, -0.62, upperY0 - 0.35, 23.68, -0.30, upperY1 + 0.35, 24.32, Mat.STEEL, UV.STRIP);
            for (double bz : new double[]{22.02, 25.98}) {
                for (double by : new double[]{upperY0 - 0.48, upperY1 + 0.48}) {
                    stud(out, -0.72, by, bz, Direction.WEST);
                }
            }
        }
    }

    private static void outletCollar(List<Part> out, double y0, double y1, double z0, double z1) {
        westRing(out, y0, y1, z0, z1, 1.05, 1.24, Mat.IRON, UV.TILE);
        westRing(out, y0, y1, z0, z1, 0.58, 1.48, Mat.BRONZE, UV.STRIP);
        // Projecting lower pouring drip spout lip + upper rain/slag drip brow shield
        box(out, -1.78, y0 - 0.55, z0 - 0.35, -0.05, y0 - 0.02, z1 + 0.35, Mat.STEEL, UV.STRIP);
        box(out, -1.62, y1 + 1.05, z0 - 1.15, 0.06, y1 + 1.45, z1 + 1.15, Mat.IRON, UV.STRIP);
        for (double bz : new double[]{z0 - 0.54, z1 + 0.54}) {
            for (double by : new double[]{y0 - 0.54, y1 + 0.54}) {
                stud(out, -1.24, by, bz, Direction.WEST);
            }
        }
    }

    private static void westRing(List<Part> out, double y0, double y1, double z0, double z1, double t, double p, Mat mat, UV uv) {
        double e = 0.08;
        box(out, -p, y0 - t, z0 - t, e, y0, z1 + t, mat, uv);
        box(out, -p, y1, z0 - t, e, y1 + t, z1 + t, mat, uv);
        box(out, -p, y0, z0 - t, e, y1, z0, mat, uv);
        box(out, -p, y0, z1, e, y1, z1 + t, mat, uv);
    }

    private static void ring(List<Part> out, double x0, double z0, double x1, double z1, double w, double y0, double y1, Mat mat, UV uv) {
        box(out, x0 - w, y0, z0 - w, x1 + w, y1, z0, mat, uv);
        box(out, x0 - w, y0, z1, x1 + w, y1, z1 + w, mat, uv);
        box(out, x0 - w, y0, z0, x0, y1, z1, mat, uv);
        box(out, x1, y0, z0, x1 + w, y1, z1, mat, uv);
    }

    /** Forged steel strap buckle plate + bronze rivets on tension bands. */
    private static void buckle(List<Part> out, double x, double y, double z, Direction face) {
        double w = 1.45, h = 1.15, p = 0.28;
        switch (face) {
            case NORTH -> {
                box(out, x - w, y - h, z - p, x + w, y + h, z + 0.04, Mat.STEEL, UV.FIT);
                stud(out, x - 0.8, y, z - p, face);
                stud(out, x + 0.8, y, z - p, face);
            }
            case SOUTH -> {
                box(out, x - w, y - h, z - 0.04, x + w, y + h, z + p, Mat.STEEL, UV.FIT);
                stud(out, x - 0.8, y, z + p, face);
                stud(out, x + 0.8, y, z + p, face);
            }
            case WEST -> {
                box(out, x - p, y - h, z - w, x + 0.04, y + h, z + w, Mat.STEEL, UV.FIT);
                stud(out, x - p, y, z - 0.8, face);
                stud(out, x - p, y, z + 0.8, face);
            }
            case EAST -> {
                box(out, x - 0.04, y - h, z - w, x + p, y + h, z + w, Mat.STEEL, UV.FIT);
                stud(out, x + p, y, z - 0.8, face);
                stud(out, x + p, y, z + 0.8, face);
            }
            default -> {}
        }
    }

    /** Bold centered riveted Foundry Crest Medallion (iron outer frame + steel plate + bronze center cross). */
    private static void foundryCrest(List<Part> out, double x, double y, double z, Direction face) {
        double hw = 2.65, hh = 2.65, p = 0.44, sp = 0.60, e = 0.08;
        switch (face) {
            case SOUTH -> {
                box(out, x - hw, y - hh, 48 - e, x + hw, y + hh, 48 + p, Mat.IRON, UV.FIT);
                box(out, x - 1.85, y - 1.85, 48 + p - 0.08, x + 1.85, y + 1.85, 48 + sp, Mat.STEEL, UV.FIT);
                box(out, x - 1.35, y - 0.36, 48 + sp - 0.04, x + 1.35, y + 0.36, 48 + sp + 0.16, Mat.BRONZE, UV.FIT);
                box(out, x - 0.36, y - 1.35, 48 + sp - 0.04, x + 0.36, y + 1.35, 48 + sp + 0.16, Mat.BRONZE, UV.FIT);
                for (double dx : new double[]{-2.10, 2.10}) for (double dy : new double[]{-2.10, 2.10}) stud(out, x + dx, y + dy, 48 + p, face);
            }
            case NORTH -> {
                box(out, x - hw, y - hh, -p, x + hw, y + hh, e, Mat.IRON, UV.FIT);
                box(out, x - 1.85, y - 1.85, -sp, x + 1.85, y + 1.85, -p + 0.08, Mat.STEEL, UV.FIT);
                box(out, x - 1.35, y - 0.36, -sp - 0.16, x + 1.35, y + 0.36, -sp + 0.04, Mat.BRONZE, UV.FIT);
                box(out, x - 0.36, y - 1.35, -sp - 0.16, x + 0.36, y + 1.35, -sp + 0.04, Mat.BRONZE, UV.FIT);
                for (double dx : new double[]{-2.10, 2.10}) for (double dy : new double[]{-2.10, 2.10}) stud(out, x + dx, y + dy, -p, face);
            }
            case EAST -> {
                box(out, 48 - e, y - hh, z - hw, 48 + p, y + hh, z + hw, Mat.IRON, UV.FIT);
                box(out, 48 + p - 0.08, y - 1.85, z - 1.85, 48 + sp, y + 1.85, z + 1.85, Mat.STEEL, UV.FIT);
                box(out, 48 + sp - 0.04, y - 0.36, z - 1.35, 48 + sp + 0.16, y + 0.36, z + 1.35, Mat.BRONZE, UV.FIT);
                box(out, 48 + sp - 0.04, y - 1.35, z - 0.36, 48 + sp + 0.16, y + 1.35, z + 0.36, Mat.BRONZE, UV.FIT);
                for (double dz : new double[]{-2.10, 2.10}) for (double dy : new double[]{-2.10, 2.10}) stud(out, 48 + p, y + dy, z + dz, face);
            }
            default -> {}
        }
    }

    /** Restrained forged vertical twin-rivet tie-bar for flanking bays (keeps hierarchy clean, zero clutter). */
    private static void tieBar(List<Part> out, double x, double y, double z, Direction face) {
        double hw = 0.44, hh = 2.15, p = 0.38, e = 0.08;
        switch (face) {
            case NORTH -> {
                box(out, x - hw, y - hh, -p, x + hw, y + hh, e, Mat.IRON, UV.FIT);
                stud(out, x, y - 1.35, -p, face);
                stud(out, x, y + 1.35, -p, face);
            }
            case SOUTH -> {
                box(out, x - hw, y - hh, 48 - e, x + hw, y + hh, 48 + p, Mat.IRON, UV.FIT);
                stud(out, x, y - 1.35, 48 + p, face);
                stud(out, x, y + 1.35, 48 + p, face);
            }
            case EAST -> {
                box(out, 48 - e, y - hh, z - hw, 48 + p, y + hh, z + hw, Mat.IRON, UV.FIT);
                stud(out, 48 + p, y - 1.35, z, face);
                stud(out, 48 + p, y + 1.35, z, face);
            }
            case WEST -> {
                box(out, -p, y - hh, z - hw, e, y + hh, z + hw, Mat.IRON, UV.FIT);
                stud(out, -p, y - 1.35, z, face);
                stud(out, -p, y + 1.35, z, face);
            }
            default -> {}
        }
    }

    private static void stud(List<Part> out, double x, double y, double z, Direction face) {
        double r = 0.30, p = 0.24, b = 0.05;
        switch (face) {
            case NORTH -> box(out, x - r, y - r, z - p, x + r, y + r, z + b, Mat.BRONZE, UV.FIT);
            case SOUTH -> box(out, x - r, y - r, z - b, x + r, y + r, z + p, Mat.BRONZE, UV.FIT);
            case WEST -> box(out, x - p, y - r, z - r, x + b, y + r, z + r, Mat.BRONZE, UV.FIT);
            case EAST -> box(out, x - b, y - r, z - r, x + p, y + r, z + r, Mat.BRONZE, UV.FIT);
            default -> {}
        }
    }

    private static void box(List<Part> out, double x0, double y0, double z0, double x1, double y1, double z1, Mat mat, UV uv) {
        if (x1 <= x0 + 1e-4 || y1 <= y0 + 1e-4 || z1 <= z0 + 1e-4) return;
        out.add(new Part(x0, y0, z0, x1, y1, z1, mat, uv));
    }

    private static void emitPart(SimpleBakedModel.Builder out, Part p, TextureAtlasSprite sprite) {
        float x0 = (float) ((p.x0() - 16.0) / 16.0), x1 = (float) ((p.x1() - 16.0) / 16.0);
        float y0 = (float) (p.y0() / 16.0), y1 = (float) (p.y1() / 16.0);
        float z0 = (float) ((p.z0() - 32.0) / 16.0), z1 = (float) ((p.z1() - 32.0) / 16.0);
        float[] bounds = new float[6];
        bounds[FaceInfo.Constants.MIN_X] = x0; bounds[FaceInfo.Constants.MAX_X] = x1;
        bounds[FaceInfo.Constants.MIN_Y] = y0; bounds[FaceInfo.Constants.MAX_Y] = y1;
        bounds[FaceInfo.Constants.MIN_Z] = z0; bounds[FaceInfo.Constants.MAX_Z] = z1;
        double dx = p.x1() - p.x0(), dy = p.y1() - p.y0(), dz = p.z1() - p.z0();

        for (Direction d : Direction.values()) {
            double du = switch (d) {
                case NORTH, SOUTH, UP, DOWN -> dx;
                case WEST, EAST -> dz;
            };
            double dv = switch (d) {
                case UP, DOWN -> dz;
                default -> dy;
            };
            double uMin = 0, uMax = 1, vMin = 0, vMax = 1;
            switch (p.uv()) {
                case TILE -> {
                    uMax = Math.max(0.0625, du / 16.0);
                    vMax = Math.max(0.0625, dv / 16.0);
                }
                case STRIP -> {
                    // Use clean middle strip of sprite for narrow bands, avoiding harsh outer 1px seam.
                    if (du >= dv) {
                        uMax = Math.max(0.125, du / 16.0);
                        vMin = 0.25;
                        vMax = 0.75;
                    } else {
                        uMin = 0.25;
                        uMax = 0.75;
                        vMax = Math.max(0.125, dv / 16.0);
                    }
                }
                case FIT -> {
                    uMin = 0.0; uMax = 1.0; vMin = 0.0; vMax = 1.0;
                }
            }
            Vector3f normal = new Vector3f(d.getStepX(), d.getStepY(), d.getStepZ());
            List<CastingModuleGeometry.MeshVertex> quad = new ArrayList<>(4);
            for (int i = 0; i < 4; i++) {
                var c = FaceInfo.fromFacing(d).getVertexInfo(i);
                double u = (i < 2) ? uMin : uMax;
                double v = (i == 0 || i == 3) ? vMin : vMax;
                quad.add(new CastingModuleGeometry.MeshVertex(
                        new Vector3f(bounds[c.xFace], bounds[c.yFace], bounds[c.zFace]),
                        new Vector3f(normal), u, v));
            }
            CastingModuleGeometry.repeatQuad(out, sprite, d, true, quad);
        }
    }

    private CastingFurnaceTrimV009() {}
}
