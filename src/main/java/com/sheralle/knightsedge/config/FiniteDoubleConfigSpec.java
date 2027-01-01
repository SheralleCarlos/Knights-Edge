package com.sheralle.knightsedge.config;

import com.electronwill.nightconfig.core.CommentedConfig;
import com.electronwill.nightconfig.core.ConfigSpec.CorrectionAction;
import com.electronwill.nightconfig.core.ConfigSpec.CorrectionListener;
import com.electronwill.nightconfig.core.UnmodifiableConfig;
import com.electronwill.nightconfig.core.file.FileConfig;
import com.electronwill.nightconfig.core.utils.UnmodifiableConfigWrapper;
import com.mojang.logging.LogUtils;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.fml.config.IConfigSpec;

import java.util.List;

/** Narrow NaN correction at the public spec boundary; Forge still owns values and ranges. */
public final class FiniteDoubleConfigSpec extends UnmodifiableConfigWrapper<ForgeConfigSpec>
        implements IConfigSpec<FiniteDoubleConfigSpec> {
    private static final CorrectionListener NOOP = (action, path, oldValue, newValue) -> { };
    private final List<ForgeConfigSpec.DoubleValue> doubles;
    private volatile boolean correcting;

    FiniteDoubleConfigSpec(ForgeConfigSpec delegate, ForgeConfigSpec.DoubleValue... doubles) {
        super(delegate);
        this.doubles = List.of(doubles);
    }

    @Override
    public boolean isCorrecting() {
        return correcting || config.isCorrecting();
    }

    @Override
    public synchronized boolean isCorrect(CommentedConfig data) {
        return config.isCorrect(data);
    }

    @Override
    public int correct(CommentedConfig data) {
        return correct(data, NOOP, null);
    }

    public int correct(CommentedConfig data, CorrectionListener listener) {
        return correct(data, listener, null);
    }

    public synchronized int correct(CommentedConfig data, CorrectionListener listener,
                                    CorrectionListener commentListener) {
        boolean previous = correcting;
        correcting = true;
        try {
            int count = correctNaN(data, listener);
            return count + config.correct(data, listener, commentListener);
        } finally {
            correcting = previous;
        }
    }

    private int correctNaN(CommentedConfig data, CorrectionListener listener) {
        int count = 0;
        for (ForgeConfigSpec.DoubleValue value : doubles) {
            List<String> path = value.getPath();
            // Do not navigate a malformed parent: Forge replaces it with a section/defaults.
            UnmodifiableConfig parent = data;
            for (int i = 0; i < path.size() - 1; i++) {
                Object child = parent.get(List.of(path.get(i)));
                parent = child instanceof UnmodifiableConfig section ? section : null;
                if (parent == null) break;
            }
            if (parent == null) continue;
            Object raw = parent.get(List.of(path.get(path.size() - 1)));
            if (raw instanceof Number number && Double.isNaN(number.doubleValue())) {
                double replacement = value.getDefault();
                data.set(path, replacement);
                listener.onCorrect(CorrectionAction.REPLACE, List.copyOf(path), raw, replacement);
                count++;
            }
        }
        // +/-Infinity and finite out-of-range numbers retain Forge's existing min/max clamp.
        return count;
    }

    @Override
    public void acceptConfig(CommentedConfig data) {
        setConfig(data);
    }

    public synchronized void setConfig(CommentedConfig data) {
        if (data != null && !isCorrect(data)) {
            correct(data, (action, path, oldValue, newValue) -> LogUtils.getLogger().warn(
                    "Config {} corrected from {} to {}", String.join(".", path), oldValue, newValue));
            if (data instanceof FileConfig file) file.save();
        }
        config.setConfig(data);
    }

    @Override
    public void afterReload() { config.afterReload(); }

    public boolean isLoaded() { return config.isLoaded(); }
    public void save() { config.save(); }
    public UnmodifiableConfig getSpec() { return config.getSpec(); }
    public UnmodifiableConfig getValues() { return config.getValues(); }
    public String getLevelComment(List<String> path) { return config.getLevelComment(path); }
    public String getLevelTranslationKey(List<String> path) { return config.getLevelTranslationKey(path); }
}
