package com.sheralle.knightsedge.event;

import com.mojang.logging.LogUtils;
import com.sheralle.knightsedge.damage.ModDamageTypes;
import com.sheralle.knightsedge.KnightsEdge;
import net.minecraft.advancements.Advancement;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.slf4j.Logger;

public class CausticSelfTrialAdvancementEvents {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final ResourceLocation ADVANCEMENT_ID = new ResourceLocation(KnightsEdge.MOD_ID, "caustic_self_trial");

    @SubscribeEvent
    public void onLivingDeath(LivingDeathEvent event) {
        if (event.getEntity().level().isClientSide()) {
            return;
        }

        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }

        if (!ModDamageTypes.isCausticCorrosion(event.getSource())) {
            LOGGER.debug(
                    "Caustic Self Trial skipped | player={} | reason=source_not_caustic_corrosion | source={}",
                    player.getScoreboardName(),
                    event.getSource().typeHolder().unwrapKey().map(Object::toString).orElse("unknown")
            );
            return;
        }

        awardAdvancement(player);
        LOGGER.info(
                "Caustic Self Trial awarded | player={} | source={}",
                player.getScoreboardName(),
                event.getSource().typeHolder().unwrapKey().map(Object::toString).orElse("unknown")
        );
    }

    private static void awardAdvancement(ServerPlayer player) {
        Advancement advancement = player.server.getAdvancements().getAdvancement(ADVANCEMENT_ID);
        if (advancement == null) {
            LOGGER.warn("Caustic Self Trial advancement missing | id={}", ADVANCEMENT_ID);
            return;
        }

        var progress = player.getAdvancements().getOrStartProgress(advancement);
        for (String remainingCriterion : progress.getRemainingCriteria()) {
            player.getAdvancements().award(advancement, remainingCriterion);
        }
    }
}
