package com.sheralle.knightsedge.client;

import net.minecraftforge.common.MinecraftForge;

public final class KnightsEdgeClient {
    private static boolean initialized = false;

    private KnightsEdgeClient() {
    }

    public static void init() {
        if (initialized) {
            return;
        }

        initialized = true;
        RidingSurgeClientActions.init();
        PhantomFlurryClientActions.init();
        MinecraftForge.EVENT_BUS.register(new StanceClientEvents());
        MinecraftForge.EVENT_BUS.addListener(MountedSpearClientActions::onRenderTick);
    }
}
