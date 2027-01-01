package com.sheralle.knightsedge.compat;

import com.sheralle.knightsedge.client.FurnacePonderScreen;
import com.sheralle.knightsedge.compat.casting.CastingCompatData;
import com.sheralle.knightsedge.util.SpearSkillParameters;
import net.minecraft.resources.ResourceLocation;
import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

public final class CastingCompatAndPonderTest {

    @Test
    public void furnacePonderCapacitiesMatchMultiblockTiers() {
        assertEquals(200, FurnacePonderScreen.furnaceTotalCapacity(2));
        assertEquals(400, FurnacePonderScreen.furnaceTotalCapacity(3));
        assertEquals(600, FurnacePonderScreen.furnaceTotalCapacity(4));
        assertEquals(6, FurnacePonderScreen.STEP_COUNT);
    }

    @Test
    public void castingCompatIdentifiersAndMoltenColorsAreDistinct() {
        assertEquals("knights_edge:mold_shaping", CastingCompatData.MOLD_SHAPING_ID.toString());
        assertEquals("knights_edge:foundry_casting", CastingCompatData.FOUNDRY_CASTING_ID.toString());
        assertEquals("knights_edge:alloy_tempering", CastingCompatData.ALLOY_TEMPERING_ID.toString());

        String[] tiers = {"wooden", "stone", "iron", "diamond", "netherite"};
        Set<Integer> colors = new HashSet<>();
        for (String tier : tiers) {
            int col = CastingCompatData.moltenColor(new ResourceLocation("knights_edge", tier));
            assertNotEquals(0, col);
            assertTrue("Molten color should be opaque ARGB for " + tier, (col >>> 24) == 0xFF);
            colors.add(col);
        }
        assertEquals("All 5 casting materials must have distinct molten colors", 5, colors.size());
    }

    @Test
    public void polearmBalanceCooldownMatchesSpec() {
        assertEquals(60, SpearSkillParameters.ridingSurgeCooldownTicks(60, 0));
        assertEquals(50, SpearSkillParameters.ridingSurgeCooldownTicks(60, 1));
        assertEquals(40, SpearSkillParameters.ridingSurgeCooldownTicks(60, 2));
        assertEquals(30, SpearSkillParameters.ridingSurgeCooldownTicks(60, 3));
        assertEquals(20, SpearSkillParameters.ridingSurgeCooldownTicks(60, 4));
        assertEquals(10, SpearSkillParameters.ridingSurgeCooldownTicks(20, 4));
    }
}
