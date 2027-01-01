package com.sheralle.knightsedge.config;

import com.sheralle.knightsedge.casting.CastingBurnCurve;
import com.sheralle.knightsedge.casting.CastingHeat;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.AtomicMoveNotSupportedException;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class KnightsEdgeConfig {
    public static final String COMMON_CONFIG_FILE_NAME = "knights_edge-common.toml";
    public static final FiniteDoubleConfigSpec COMMON_SPEC;
    private static final Pattern SIMPLE_ASSIGNMENT_PATTERN_TEMPLATE = Pattern.compile("(?m)^(\\s*%s\\s*=\\s*)([^\\r\\n#]+)(.*)$");

    public static final ForgeConfigSpec.DoubleValue UNDEAD_REPAIR_BASE_CHANCE;
    public static final ForgeConfigSpec.IntValue DEEP_POISON_DAMAGE_INTERVAL_TICKS;
    public static final ForgeConfigSpec.DoubleValue STANCE_CHARGING_DAMAGE_REDUCTION;
    public static final ForgeConfigSpec.DoubleValue DOUBLE_EDGE_SELF_DAMAGE_CHANCE;
    public static final ForgeConfigSpec.DoubleValue SPEAR_HELD_MOVEMENT_PENALTY;
    public static final ForgeConfigSpec.DoubleValue SPEAR_REACH_DISTANCE;
    public static final ForgeConfigSpec.DoubleValue DEEP_POISON_DAMAGE_RATIO;
    public static final ForgeConfigSpec.DoubleValue DEEP_POISON_SUSPEND_THRESHOLD;
    public static final ForgeConfigSpec.DoubleValue VENOMOUS_II_CAPACITY_MULTIPLIER;
    public static final ForgeConfigSpec.BooleanValue KINETIC_DEBUG_ENABLED;
    public static final ForgeConfigSpec.BooleanValue KINETIC_DEBUG_ACTION_BAR;
    public static final ForgeConfigSpec.BooleanValue KINETIC_DEBUG_LOG;
    public static final ForgeConfigSpec.IntValue CASTING_BURN_CURVE_MINIMUM_C;
    public static final ForgeConfigSpec.IntValue CASTING_BURN_CURVE_MAXIMUM_C;
    public static final ForgeConfigSpec.DoubleValue GE_RIDING_SURGE_DAMAGE_RATIO;
    public static final ForgeConfigSpec.DoubleValue GE_RIDING_SURGE_LEVEL_BONUS;
    public static final ForgeConfigSpec.IntValue GE_RIDING_SURGE_COOLDOWN_TICKS;
    public static final ForgeConfigSpec.DoubleValue SPEAR_PHANTOM_FLURRY_DAMAGE_SCALE;
    public static final ForgeConfigSpec.IntValue SPEAR_PHANTOM_FLURRY_COOLDOWN_TICKS;

    static {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();

        builder.comment("Knight's Edge common configuration.").push("general");
        UNDEAD_REPAIR_BASE_CHANCE = builder
                .comment("Base chance used by the Undead Repair formula: P = baseChance + (Level - 1) * (baseChance - 0.01).")
                .defineInRange("undead_repair_base_chance", 0.07D, 0.0D, 1.0D);
        DEEP_POISON_DAMAGE_INTERVAL_TICKS = builder
                .comment("Ticks between Deep Poison damage pulses.")
                .defineInRange("deep_poison_interval_ticks", 60, 1, 1200);
        STANCE_CHARGING_DAMAGE_REDUCTION = builder
                .comment("Damage reduction factor during future stance charging.")
                .defineInRange("stance_damage_reduction", 0.10D, 0.0D, 1.0D);
        DOUBLE_EDGE_SELF_DAMAGE_CHANCE = builder
                .comment("Chance for the future Double Edge self-damage trigger.")
                .defineInRange("double_edged_self_damage_chance", 0.01D, 0.0D, 1.0D);
        SPEAR_HELD_MOVEMENT_PENALTY = builder
                .comment("Reserved baseline movement penalty while holding a spear.")
                .defineInRange("spear_held_movement_penalty", 0.10D, 0.0D, 1.0D);
        SPEAR_REACH_DISTANCE = builder
                .comment("Reserved baseline spear reach distance.")
                .defineInRange("spear_reach_distance", 6.0D, 0.0D, 32.0D);
        DEEP_POISON_DAMAGE_RATIO = builder
                .comment("Reserved Deep Poison damage ratio.")
                .defineInRange("deep_poison_damage_ratio", 0.05D, 0.0D, 1.0D);
        DEEP_POISON_SUSPEND_THRESHOLD = builder
                .comment("Reserved Deep Poison suspend threshold.")
                .defineInRange("deep_poison_suspend_threshold", 0.30D, 0.0D, 1.0D);
        VENOMOUS_II_CAPACITY_MULTIPLIER = builder
                .comment("Reserved Venomous II poison capacity multiplier.")
                .defineInRange("venomous_ii_capacity_multiplier", 1.20D, 0.0D, 100.0D);
        CASTING_BURN_CURVE_MINIMUM_C = builder
                .comment("Lower endpoint of the continuous irregular casting curve; increasing main trend with small local dips, 1 to 6.5 units/tick.")
                .defineInRange("casting_burn_curve_minimum_c", 0, 0, CastingHeat.MAX_TEMPERATURE - 1);
        CASTING_BURN_CURVE_MAXIMUM_C = builder
                .comment("Upper endpoint; u is clamped to [0,1]. Must be greater than the lower endpoint.")
                .defineInRange("casting_burn_curve_maximum_c", CastingHeat.MAX_TEMPERATURE, 1, CastingHeat.MAX_TEMPERATURE);
        GE_RIDING_SURGE_DAMAGE_RATIO = builder
                .comment("Base damage multiplier for Ge Riding Surge (Level I), multiplied by 3D kinetic speed. Tune freely.")
                .defineInRange("ge_riding_surge_damage_ratio", 1.35D, 0.1D, 10.0D);
        GE_RIDING_SURGE_LEVEL_BONUS = builder
                .comment("Additional damage ratio per Riding Surge enchantment level above I.")
                .defineInRange("ge_riding_surge_level_bonus", 0.20D, 0.0D, 5.0D);
        GE_RIDING_SURGE_COOLDOWN_TICKS = builder
                .comment("Cooldown in ticks for Ge Riding Surge (20 ticks = 1s).")
                .defineInRange("ge_riding_surge_cooldown_ticks", 60, 10, 600);
        SPEAR_PHANTOM_FLURRY_DAMAGE_SCALE = builder
                .comment("Global damage scale for Spear Phantom Flurry 3-hit combo (0.55x / 0.65x / 0.95x).")
                .defineInRange("spear_phantom_flurry_damage_scale", 1.0D, 0.1D, 10.0D);
        SPEAR_PHANTOM_FLURRY_COOLDOWN_TICKS = builder
                .comment("Cooldown in ticks for Spear Phantom Flurry (20 ticks = 1s).")
                .defineInRange("spear_phantom_flurry_cooldown_ticks", 80, 20, 600);
        builder.pop();

        builder.comment("Kinetic combat debug output toggles.").push("kineticDebug");
        KINETIC_DEBUG_ENABLED = builder
                .comment("Master switch for all kinetic combat debug output.")
                .define("kineticDebugEnabled", false);
        KINETIC_DEBUG_ACTION_BAR = builder
                .comment("Show kinetic combat debug in the in-game action bar.")
                .define("kineticDebugActionBar", false);
        KINETIC_DEBUG_LOG = builder
                .comment("Write kinetic combat debug lines to the log.")
                .define("kineticDebugLog", false);
        builder.pop();

        COMMON_SPEC = new FiniteDoubleConfigSpec(builder.build(),
                UNDEAD_REPAIR_BASE_CHANCE, STANCE_CHARGING_DAMAGE_REDUCTION,
                DOUBLE_EDGE_SELF_DAMAGE_CHANCE, SPEAR_HELD_MOVEMENT_PENALTY,
                SPEAR_REACH_DISTANCE, DEEP_POISON_DAMAGE_RATIO,
                DEEP_POISON_SUSPEND_THRESHOLD, VENOMOUS_II_CAPACITY_MULTIPLIER,
                GE_RIDING_SURGE_DAMAGE_RATIO, GE_RIDING_SURGE_LEVEL_BONUS,
                SPEAR_PHANTOM_FLURRY_DAMAGE_SCALE);
    }

    private KnightsEdgeConfig() {
    }

    public static boolean isKineticDebugEnabled() {
        return KINETIC_DEBUG_ENABLED.get();
    }

    public static boolean shouldShowKineticDebugActionBar() {
        return false;
    }

    public static boolean shouldLogKineticDebug() {
        return isKineticDebugEnabled() && KINETIC_DEBUG_LOG.get();
    }

    public static double getUndeadRepairBaseChance() {
        return UNDEAD_REPAIR_BASE_CHANCE.get();
    }

    public static double getDoubleEdgedSelfDamageChance() {
        return DOUBLE_EDGE_SELF_DAMAGE_CHANCE.get();
    }

    public static void setUndeadRepairBaseChance(double value) {
        UNDEAD_REPAIR_BASE_CHANCE.set(value);
    }

    public static void resetUndeadRepairBaseChance() {
        UNDEAD_REPAIR_BASE_CHANCE.set(UNDEAD_REPAIR_BASE_CHANCE.getDefault());
    }

    public static Path getCommonConfigPath() {
        return FMLPaths.CONFIGDIR.get().resolve(COMMON_CONFIG_FILE_NAME);
    }

    public static CastingBurnCurve.Domain getCastingBurnDomain() {
        int minimum = CASTING_BURN_CURVE_MINIMUM_C.get();
        int maximum = CASTING_BURN_CURVE_MAXIMUM_C.get();
        // A manually edited invalid pair must never divide by zero during a server tick.
        return minimum < maximum
                ? new CastingBurnCurve.Domain(minimum, maximum)
                : new CastingBurnCurve.Domain(0, CastingHeat.MAX_TEMPERATURE);
    }

    public static void setCastingBurnDomain(CastingBurnCurve.Domain domain) throws IOException {
        if (domain == null || domain.maximumC() > CastingHeat.MAX_TEMPERATURE)
            throw new IllegalArgumentException("Casting burn domain exceeds the furnace temperature limit");
        Path configPath = getCommonConfigPath();
        Files.createDirectories(configPath.getParent());
        String content = Files.exists(configPath) ? Files.readString(configPath, StandardCharsets.UTF_8) : "";
        content = replaceGeneralScalar(content, "casting_burn_curve_minimum_c", Integer.toString(domain.minimumC()));
        content = replaceGeneralScalar(content, "casting_burn_curve_maximum_c", Integer.toString(domain.maximumC()));
        Path temporary = Files.createTempFile(configPath.getParent(), ".knights-edge-casting-", ".tmp");
        try {
            Files.writeString(temporary, content, StandardCharsets.UTF_8);
            try {
                Files.move(temporary, configPath, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException exception) {
                throw new IOException("Atomic configuration replacement is unavailable", exception);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
        CASTING_BURN_CURVE_MINIMUM_C.set(domain.minimumC());
        CASTING_BURN_CURVE_MAXIMUM_C.set(domain.maximumC());
    }

    private static String replaceGeneralScalar(String content, String key, String value) {
        String newline = content.contains("\r\n") ? "\r\n" : "\n";
        String insertion = key + " = " + value + newline;
        Matcher header = Pattern.compile("(?m)^[\\t ]*\\[general\\][\\t ]*(?:#[^\\r\\n]*)?\\r?$").matcher(content);
        if (!header.find())
            return content + (content.isEmpty() || content.endsWith("\n") ? "" : newline)
                    + "[general]" + newline + insertion;
        int lineEnd = content.indexOf('\n', header.end());
        int start = lineEnd < 0 ? content.length() : lineEnd + 1;
        Matcher next = Pattern.compile("(?m)^[\\t ]*\\[").matcher(content);
        int end = next.find(start) ? next.start() : content.length();
        String body = content.substring(start, end);
        Matcher assignment = Pattern.compile(String.format(Locale.ROOT,
                SIMPLE_ASSIGNMENT_PATTERN_TEMPLATE.pattern(), Pattern.quote(key))).matcher(body);
        body = assignment.find()
                ? assignment.replaceFirst(Matcher.quoteReplacement(assignment.group(1) + value + assignment.group(3)))
                : body + (body.isEmpty() || body.endsWith("\n") ? "" : newline) + insertion;
        return content.substring(0, start) + (lineEnd < 0 ? newline : "") + body + content.substring(end);
    }

    public static void persistUndeadRepairBaseChance() throws IOException {
        persistScalarConfigValue("undead_repair_base_chance", formatConfigDouble(getUndeadRepairBaseChance()));
    }

    public static void persistResetUndeadRepairBaseChance() throws IOException {
        persistScalarConfigValue("undead_repair_base_chance", formatConfigDouble(UNDEAD_REPAIR_BASE_CHANCE.getDefault()));
    }

    private static void persistScalarConfigValue(String key, String formattedValue) throws IOException {
        Path configPath = getCommonConfigPath();
        if (!Files.exists(configPath)) {
            Files.createDirectories(configPath.getParent());
            Files.writeString(configPath, "", StandardCharsets.UTF_8);
        }

        String content = Files.readString(configPath, StandardCharsets.UTF_8);
        Pattern keyPattern = Pattern.compile(String.format(Locale.ROOT, SIMPLE_ASSIGNMENT_PATTERN_TEMPLATE.pattern(), Pattern.quote(key)));
        Matcher matcher = keyPattern.matcher(content);
        if (matcher.find()) {
            String updated = matcher.replaceFirst(Matcher.quoteReplacement(matcher.group(1) + formattedValue + matcher.group(3)));
            Files.writeString(configPath, updated, StandardCharsets.UTF_8);
            return;
        }

        String insertion = String.format(Locale.ROOT, "%s = %s%n", key, formattedValue);
        String updatedContent;
        int generalSectionIndex = content.indexOf("[general]");
        if (generalSectionIndex >= 0) {
            int nextSectionIndex = content.indexOf("\n[", generalSectionIndex + 1);
            if (nextSectionIndex >= 0) {
                updatedContent = content.substring(0, nextSectionIndex) + insertion + content.substring(nextSectionIndex);
            } else {
                if (!content.endsWith(System.lineSeparator()) && !content.endsWith("\n")) {
                    content += System.lineSeparator();
                }
                updatedContent = content + insertion;
            }
        } else {
            if (!content.isEmpty() && !content.endsWith(System.lineSeparator()) && !content.endsWith("\n")) {
                content += System.lineSeparator();
            }
            updatedContent = content + "[general]" + System.lineSeparator() + insertion;
        }

        Files.writeString(configPath, updatedContent, StandardCharsets.UTF_8);
    }

    private static String formatConfigDouble(double value) {
        return String.format(Locale.ROOT, "%.4f", value)
                .replaceAll("0+$", "")
                .replaceAll("\\.$", ".0");
    }
}
