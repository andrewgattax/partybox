package ch.usi.partyboxbe.config;

import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Variante override: porta a {@code ON DELETE CASCADE} la FK {@code measurement_overrides.user_id → users.id}
 * sui DB creati prima che l'entity la dichiarasse così ({@code ddl-auto: update} non modifica i vincoli
 * esistenti). Serve perché il DB è condiviso con il backend di main, che non conosce gli override: senza
 * cascade il suo "elimina utenti" fallisce con un errore di FK.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OverrideForeignKeyFix implements ApplicationRunner {

    private final JdbcTemplate jdbc;

    @Override
    public void run(ApplicationArguments args) {
        List<String> constraints = jdbc.queryForList("""
                SELECT CONSTRAINT_NAME FROM information_schema.REFERENTIAL_CONSTRAINTS
                WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'measurement_overrides'
                  AND REFERENCED_TABLE_NAME = 'users' AND DELETE_RULE <> 'CASCADE'""", String.class);
        for (String name : constraints) {
            jdbc.execute("ALTER TABLE measurement_overrides DROP FOREIGN KEY `" + name + "`");
            jdbc.execute("ALTER TABLE measurement_overrides ADD CONSTRAINT `" + name
                    + "` FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE");
            log.info("[DB] FK {} di measurement_overrides portata a ON DELETE CASCADE", name);
        }
    }
}
