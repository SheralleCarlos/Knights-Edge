package com.sheralle.knightsedge.client.mixin;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.loading.FMLLoader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** Bootstrap uses loader metadata only; optional client classes are never linked here. */
public final class CastingUploadMixinPluginV001 implements IMixinConfigPlugin {
    private static Boolean supported;

    public static synchronized boolean supported() {
        if (supported != null) return supported;
        try {
            if (FMLLoader.getDist() != Dist.CLIENT) return false;
            var versions = FMLLoader.versionInfo();
            var mods = FMLLoader.getLoadingModList();
            if (versions == null || mods == null) return false;
            boolean valid = versions.mcVersion().equals("1.20.1")
                    && versions.forgeVersion().equals("47.4.10");
            var iris = mods.getModFileById("oculus");
            var sodium = mods.getModFileById("embeddium");
            valid &= iris != null && sodium != null;
            if (valid) {
                valid = hash(iris.getFile().getFilePath()).equals(
                        "0945DF0CBA0F62B3901DD80C3268E5311B770ECE78C78037A45DB12AC0425FEF")
                        && hash(sodium.getFile().getFilePath()).equals(
                        "EED3D1325F2ACC2FD4E69BB495E5CCB91D962126AC5330F0582EBC2A3DAF47FB");
            }
            supported = valid;
            return valid;
        } catch (Throwable unsupported) {
            supported = false;
            return false;
        }
    }

    private static String hash(Path path) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream in = Files.newInputStream(path)) {
            byte[] bytes = new byte[32768];
            for (int count; (count = in.read(bytes)) >= 0;) digest.update(bytes, 0, count);
        }
        return HexFormat.of().withUpperCase().formatHex(digest.digest());
    }

    public void onLoad(String mixinPackage) {}
    public String getRefMapperConfig() { return null; }
    public boolean shouldApplyMixin(String target, String mixin) {
        if (mixin != null && mixin.endsWith("PlayerRendererElytraFixMixin")) return true;
        return supported();
    }
    public void acceptTargets(Set<String> mine, Set<String> others) {}
    public List<String> getMixins() { return null; }
    public void preApply(String target, ClassNode node, String mixin, IMixinInfo info) {}
    public void postApply(String target, ClassNode node, String mixin, IMixinInfo info) {}
}
