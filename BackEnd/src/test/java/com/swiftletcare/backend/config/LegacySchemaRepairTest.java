package com.swiftletcare.backend.config;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LegacySchemaRepairTest {

    private final JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
    private final LegacySchemaRepair repair = new LegacySchemaRepair(jdbcTemplate);

    @Test
    void addsDefaultsToTelegramColumnsLeftBehindByTheRemovedFeature() {
        when(jdbcTemplate.queryForObject(anyString(), eq(Integer.class), anyString(), anyString()))
                .thenReturn(1);

        repair.repairColumnsLeftByRemovedFeatures();

        // Without a default, Hibernate's inserts trip the NOT NULL constraint.
        verify(jdbcTemplate).execute(
                "alter table bird_tracking_logs alter column telegram_attempts set default 0");
        verify(jdbcTemplate).execute(
                "alter table bird_tracking_logs alter column telegram_notified set default false");
        verify(jdbcTemplate).execute(
                "alter table bird_tracking_logs alter column telegram_text_notified set default false");
    }

    @Test
    void leavesColumnsAloneWhenTheyAlreadyHaveDefaults() {
        when(jdbcTemplate.queryForObject(anyString(), eq(Integer.class), anyString(), anyString()))
                .thenReturn(0);

        repair.repairColumnsLeftByRemovedFeatures();

        verify(jdbcTemplate, never()).execute(anyString());
    }

    @Test
    void keepsStartingUpWhenTheTableOrPermissionsAreMissing() {
        when(jdbcTemplate.queryForObject(anyString(), eq(Integer.class), anyString(), anyString()))
                .thenThrow(new org.springframework.jdbc.BadSqlGrammarException(
                        "probe", "select 1", new java.sql.SQLException("missing table")));

        // A fresh database or a restricted user must not abort application startup.
        repair.repairColumnsLeftByRemovedFeatures();

        verify(jdbcTemplate, never()).execute(anyString());
    }
}
