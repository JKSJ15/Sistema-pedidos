package com.example.orderservice.integration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ContextoIntegrationTest extends AbstractIntegrationTest {

    @Test
    @DisplayName("contexto sobe com Flyway V1-V6 aplicadas e schema validado pelo Hibernate")
    void deveSubirContextoComMigrations() {
        var versoes = jdbc.queryForList(
                "select version from flyway_schema_history_orders "
                        + "where success and type = 'SQL' order by installed_rank", String.class);

        assertThat(versoes).containsExactly("1", "2", "3", "4", "5", "6", "7");
    }
}
