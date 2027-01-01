package com.sheralle.knightsedge.registry;

import com.sheralle.knightsedge.KnightsEdge;
import com.sheralle.knightsedge.util.ActionSoundGate.Action;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public final class ModSounds {
    public static final DeferredRegister<SoundEvent> SOUND_EVENTS =
            DeferredRegister.create(ForgeRegistries.SOUND_EVENTS, KnightsEdge.MOD_ID);

    public static final RegistryObject<SoundEvent> POISON_CAULDRON_SLUDGE_LEVEL_1 = register("block.poison_cauldron.sludge.level1");
    public static final RegistryObject<SoundEvent> POISON_CAULDRON_SLUDGE_LEVEL_2 = register("block.poison_cauldron.sludge.level2");
    public static final RegistryObject<SoundEvent> POISON_CAULDRON_SLUDGE_LEVEL_3 = register("block.poison_cauldron.sludge.level3");
    public static final RegistryObject<SoundEvent> HAMMER_DEEPSLATE = register("action.hammer_deepslate");
    public static final RegistryObject<SoundEvent> BELLOWS_PULL_PUSH = register("action.bellows_pull_push");
    public static final RegistryObject<SoundEvent> VALVE_COPPER_TURN = register("action.valve_copper_turn");
    public static final RegistryObject<SoundEvent> VALVE_COPPER_SHAKE = register("action.valve_copper_shake");
    public static final RegistryObject<SoundEvent> MATERIAL_WOOD_DROP = register("action.material_wood_drop");
    public static final RegistryObject<SoundEvent> MATERIAL_STONE_DROP = register("action.material_stone_drop");
    public static final RegistryObject<SoundEvent> MATERIAL_INGOT_DROP = register("action.material_ingot_drop");
    public static final RegistryObject<SoundEvent> MATERIAL_DIAMOND_DROP = register("action.material_diamond_drop");
    public static final RegistryObject<SoundEvent> FUEL_SOLID_INSERT = register("action.fuel_solid_insert");
    public static final RegistryObject<SoundEvent> FUEL_LAVA_POUR = register("action.fuel_lava_pour");
    public static final RegistryObject<SoundEvent> SHIELD_THRUST_MOTION = register("action.shield_thrust_motion");
    public static final RegistryObject<SoundEvent> SHIELD_BASH_IMPACT = register("action.shield_bash_impact");

    public static final RegistryObject<SoundEvent> VENOM_TEMPER_START = register("action.venom_temper_start");
    public static final RegistryObject<SoundEvent> GE_HOOK_SWING = register("action.ge_hook_swing");
    public static final RegistryObject<SoundEvent> GE_HOOK_HIT = register("action.ge_hook_hit");
    public static final RegistryObject<SoundEvent> GE_SMASH_WINDUP = register("action.ge_smash_windup");
    public static final RegistryObject<SoundEvent> GE_SMASH_IMPACT = register("action.ge_smash_impact");
    public static final RegistryObject<SoundEvent> SPEAR_THRUST_SWING = register("action.spear_thrust_swing");
    public static final RegistryObject<SoundEvent> SPEAR_THRUST_HIT = register("action.spear_thrust_hit");
    public static final RegistryObject<SoundEvent> SPEAR_PHALANX_BRACE = register("action.spear_phalanx_brace");
    public static final RegistryObject<SoundEvent> SPEAR_FLURRY_THRUST = register("action.spear_flurry_thrust");
    public static final RegistryObject<SoundEvent> STANCE_CHARGE = register("action.stance_charge");
    public static final RegistryObject<SoundEvent> STANCE_SWEEP = register("action.stance_sweep");
    public static final RegistryObject<SoundEvent> SPEAR_MOUNT_THRUST = register("action.spear_mount_thrust");
    public static final RegistryObject<SoundEvent> SPEAR_MOUNT_CHARGE = register("action.spear_mount_charge");
    public static final RegistryObject<SoundEvent> SPEAR_ELYTRA_STRIKE = register("action.spear_elytra_strike");

    private ModSounds() {
    }

    private static RegistryObject<SoundEvent> register(String name) {
        ResourceLocation id = new ResourceLocation(KnightsEdge.MOD_ID, name);
        return SOUND_EVENTS.register(name, () -> SoundEvent.createVariableRangeEvent(id));
    }

    public static void play(Level level, BlockPos pos, RegistryObject<SoundEvent> sound) {
        play(level, pos, sound, SoundSource.BLOCKS);
    }

    public static void play(Level level, BlockPos pos, RegistryObject<SoundEvent> sound, SoundSource source) {
        play(level, pos, sound, source, 1.0F, 1.0F);
    }

    public static void play(Level level, BlockPos pos, RegistryObject<SoundEvent> sound, SoundSource source, float volume, float pitch) {
        if (level == null || level.isClientSide || sound == null) return;
        level.playSound(null, pos, sound.get(), source, volume, pitch);
    }

    public static Action materialAction(ItemStack stack) {
        return stack.is(ItemTags.PLANKS) ? Action.WOOD
                : stack.is(Items.COBBLESTONE) || stack.is(Items.DEEPSLATE) ? Action.STONE
                : stack.is(Items.IRON_INGOT) || stack.is(Items.NETHERITE_INGOT) ? Action.INGOT
                : stack.is(Items.DIAMOND) ? Action.DIAMOND : null;
    }

    public static void playMaterialDrop(Level level, BlockPos pos, ItemStack stack) {
        Action action = materialAction(stack);
        RegistryObject<SoundEvent> sound = action == Action.WOOD ? MATERIAL_WOOD_DROP
                : action == Action.STONE ? MATERIAL_STONE_DROP
                : action == Action.INGOT ? MATERIAL_INGOT_DROP
                : action == Action.DIAMOND ? MATERIAL_DIAMOND_DROP : null;
        if (sound != null) play(level, pos, sound);
    }

    public static void register(IEventBus eventBus) {
        SOUND_EVENTS.register(eventBus);
    }
}
