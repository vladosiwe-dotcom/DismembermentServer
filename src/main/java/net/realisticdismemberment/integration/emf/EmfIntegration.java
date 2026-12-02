package net.realisticdismemberment.integration.emf;

import net.realisticdismemberment.RealisticDismemberment;
import net.realisticdismemberment.client.render.LivingBodyRenderer;
import traben.entity_model_features.EMFAnimationApi;

/**
 * Entity Model Features (used by Fresh Animations and other model packs) animates a customised model while it is being
 * rendered, after vanilla's {@code setupAnim}, overwriting every pose and visibility change made there. For those
 * models the severed-part hiding and the injury poses are applied from EMF's own animation-end hook instead
 * ({@link EMFAnimationApi#registerAnimationHook}). Loaded only when EMF is installed.
 */
public final class EmfIntegration {
    private EmfIntegration() {}

    public static void init() {
        LivingBodyRenderer.setExternalAnimator(EMFAnimationApi::isModelAnimatedByEMF);
        // EMF moves a customised part's boxes into custom children of the (then empty) vanilla part
        net.realisticdismemberment.client.render.PartGeometry.setCustomGeometry(EMFAnimationApi::isModelPartCustomToEMF);
        try {
            EMFAnimationApi.registerAnimationHook(new EMFAnimationApi.EMFAnimationHook() {
                @Override
                public void onAnimationEnd(AnimationContext context, boolean firstPersonHand) {
                    Object entity = EMFAnimationApi.getCurrentEntity();
                    net.realisticdismemberment.client.combat.WeaponAnimationController.afterExternalAnimation(entity);
                    LivingBodyRenderer.afterExternalAnimation(entity);
                }
            });
            RealisticDismemberment.LOGGER.info("Entity Model Features {} detected (API {}): severed parts follow its animated models",
                    net.neoforged.fml.ModList.get().getModContainerById("entity_model_features").map(c -> c.getModInfo().getVersion().toString()).orElse("?"),
                    EMFAnimationApi.getApiVersion());
        } catch (Exception e) {
            LivingBodyRenderer.setExternalAnimator(null);
            net.realisticdismemberment.client.render.PartGeometry.setCustomGeometry(part -> false);
            RealisticDismemberment.LOGGER.error("Could not register with Entity Model Features; customised models will not hide severed parts", e);
        }
    }
}
