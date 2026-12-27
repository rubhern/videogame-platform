package com.videogameplatform.catalogue.adapter.persistence.releases;

import com.videogameplatform.catalogue.adapter.persistence.attention.JdbcStoredAttentionStore;
import com.videogameplatform.catalogue.domain.AttentionWeights;
import javax.sql.DataSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/** Settles the stored attention a test changed, as the background step does (ATT-010). */
public final class StoredAttentionFixture {

    private StoredAttentionFixture() {}

    public static void settle(DataSource dataSource, AttentionWeights weights) {
        var store = new JdbcStoredAttentionStore(new NamedParameterJdbcTemplate(dataSource));
        var scale = store.scale();
        var strongest = store.strongestLevels(weights.inheritedShare());
        if (!scale.weights().equals(weights) || !scale.levels().equals(strongest)) {
            store.replace(scale, weights, strongest);
        }
        while (store.rescore(1_000) > 0) {
            // Each call is one bounded transaction.
        }
    }
}
