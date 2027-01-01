package com.sheralle.knightsedge.util;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;

/** Server-thread interaction gates. Keys identify a target, never a held item, hand or hotbar slot. */
public final class ActionSoundGate {
    public enum Action {
        HAMMER("hammer_deepslate"), BELLOWS("bellows_pull_push"), VALVE("valve_copper_turn"),
        WOOD("material_wood_drop"), STONE("material_stone_drop"), INGOT("material_ingot_drop"),
        DIAMOND("material_diamond_drop"), SOLID_FUEL("fuel_solid_insert"), LAVA("fuel_lava_pour"),
        SHIELD_THRUST("shield_thrust_motion");
        private final String key;
        Action(String key) { this.key = "action." + key; }
        public String soundKey() { return key; }
        public int ticks() { return Durations.TICKS.get(this); }
    }
    private static final class Durations {
        private static final Map<Action,Integer> TICKS = load();
        private static Map<Action,Integer> load() {
            Properties values = new Properties();
            try (InputStream stream = ActionSoundGate.class.getResourceAsStream(
                    "/assets/knights_edge/action-sound-durations.properties")) {
                if (stream == null) throw new IllegalStateException("Missing action sound duration metadata");
                values.load(stream);
            } catch (IOException error) { throw new IllegalStateException("Action sound durations", error); }
            if (values.size() != Action.values().length) throw new IllegalStateException("Action duration inventory");
            var result = new java.util.EnumMap<Action,Integer>(Action.class);
            for (Action action : Action.values()) {
                String raw = values.getProperty(action.key);
                if (raw == null || !raw.matches("[1-9][0-9]{0,3}")) throw new IllegalStateException("Invalid duration " + action.key);
                result.put(action, Integer.parseInt(raw));
            }
            return Map.copyOf(result);
        }
    }
    private record Window(long start, int ticks) {
        boolean ready(long tick) { return tick >= start && tick - start >= ticks; }
    }
    // Level scopes retain a position across BE replacement/unload. Server scopes retain a UUID
    // across item/slot/dimension changes. An unloaded world/server cannot retain these weak scopes.
    private static final Map<Object,Map<Object,Window>> SCOPES = new WeakHashMap<>();
    private ActionSoundGate() { }
    public static synchronized boolean ready(Object scope, Object target, long tick) {
        if (scope == null || target == null || tick < 0) return false;
        Map<Object,Window> targets = SCOPES.get(scope);
        Window window = targets == null ? null : targets.get(target);
        return window == null || window.ready(tick);
    }
    /** Call only after a validated interaction actually succeeds, on the same server thread. */
    public static synchronized void succeeded(Object scope, Object target, long tick, Action action) {
        if (action == null || !ready(scope,target,tick)) throw new IllegalStateException("Interaction was not admitted");
        Map<Object,Window> targets = SCOPES.computeIfAbsent(scope, ignored -> new HashMap<>());
        targets.values().removeIf(window -> window.ready(tick));
        targets.put(target, new Window(tick,action.ticks()));
    }
    /** The mutation callback is never invoked during cooldown; failure does not reserve time. */
    public static synchronized boolean attempt(Object scope, Object target, long tick, Action action, BooleanSupplier mutation) {
        if (!ready(scope,target,tick)) return false;
        if (!mutation.getAsBoolean()) return false;
        succeeded(scope,target,tick,action);
        return true;
    }
    public static synchronized void forgetScope(Object scope) { SCOPES.remove(scope); }
}
