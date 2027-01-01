package com.sheralle.knightsedge.client;

import net.minecraft.client.Minecraft;

/** Client-only bridge so server classloaders never touch Screen classes. */
public final class KnightsHandbookClient {
    private static int lastChapter = 0;
    private static int lastSpread = 0;

    private KnightsHandbookClient() { }

    public static void open() {
        Minecraft mc = Minecraft.getInstance();
        mc.setScreen(new KnightsHandbookScreen(lastChapter, lastSpread));
    }

    static void remember(int chapter, int spread) {
        lastChapter = chapter;
        lastSpread = spread;
    }
}
