package com.videogameplatform.catalogue.application.attention;

/**
 * Keeps the attention stored for Explorar catálogo (ATT-010) in step with the operator's weights,
 * the strongest signals of the catalogue and the signals each synchronization or editorial list
 * changes. It reads local data only and never calls a provider.
 */
public interface ReconcileStoredAttentionUseCase {

    /**
     * One bounded step. Everything it needs is durable, so it may stop at any point, run in several
     * instances at once and continue in the next step.
     */
    void reconcile();
}
