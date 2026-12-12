package com.swiftletcare.backend.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Repairs schema left behind by earlier versions of the notification model.
 *
 * <p>{@code ddl-auto: update} only adds columns; it never relaxes or drops one. A
 * build that shipped Discord-only delivery left the {@code telegram_*} columns as
 * {@code NOT NULL} without a default. Telegram delivery is back, but any database
 * created during that window still needs the defaults restored before rows can be
 * inserted. Giving them defaults keeps the historical rows readable while letting
 * new alerts in.</p>
 */
@Component
public class LegacySchemaRepair {

    private static final Logger log = LoggerFactory.getLogger(LegacySchemaRepair.class);

    private final JdbcTemplate jdbcTemplate;

    public LegacySchemaRepair(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** Runs after Hibernate has created or updated the schema. */
    @EventListener(ApplicationReadyEvent.class)
    public void repairColumnsLeftByRemovedFeatures() {
        setDefaultWhenMissing("bird_tracking_logs", "telegram_attempts", "0");
        setDefaultWhenMissing("bird_tracking_logs", "telegram_notified", "false");
        setDefaultWhenMissing("bird_tracking_logs", "telegram_text_notified", "false");
    }

    /** Applies a default only when the column exists and has none yet. */
    private void setDefaultWhenMissing(String table, String column, String value) {
        try {
            Integer withoutDefault = jdbcTemplate.queryForObject("""
                    select count(*) from information_schema.columns
                    where table_name = ? and column_name = ? and column_default is null
                    """, Integer.class, table, column);
            if (withoutDefault == null || withoutDefault == 0) return;

            jdbcTemplate.execute(
                    "alter table " + table + " alter column " + column + " set default " + value);
            log.info("Applied a default to legacy column {}.{} so new rows can be inserted", table, column);
        } catch (RuntimeException exception) {
            // A missing table or a restricted database user must not stop startup.
            log.warn("Could not apply a default to legacy column {}.{} ({})",
                    table, column, exception.getClass().getSimpleName());
        }
    }
}
