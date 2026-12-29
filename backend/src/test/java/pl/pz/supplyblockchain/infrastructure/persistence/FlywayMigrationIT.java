package pl.pz.supplyblockchain.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = ".+")
class FlywayMigrationIT {

    @Autowired
    private DataSource dataSource;

    @Test
    void migrationsApplyAndTablesExist() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        int commands = jdbc.queryForObject(
                "SELECT count(*) FROM information_schema.tables WHERE table_name = 'commands'",
                Integer.class);
        int challenges = jdbc.queryForObject(
                "SELECT count(*) FROM information_schema.tables WHERE table_name = 'auth_challenges'",
                Integer.class);
        int sessions = jdbc.queryForObject(
                "SELECT count(*) FROM information_schema.tables WHERE table_name = 'auth_sessions'",
                Integer.class);
        int components = jdbc.queryForObject(
                "SELECT count(*) FROM information_schema.tables WHERE table_name = 'batch_components'",
                Integer.class);
        int sendRejected = columnCount(jdbc, "transaction_attempts", "send_rejected_at");
        int dppHash = columnCount(jdbc, "batch_projections", "dpp_metadata_hash");
        int retryCount = columnCount(jdbc, "commands", "retry_count");
        Integer migrationVersion = jdbc.queryForObject(
                "SELECT max(CAST(version AS INTEGER)) FROM flyway_schema_history WHERE success = TRUE",
                Integer.class);

        assertThat(commands).isEqualTo(1);
        assertThat(challenges).isEqualTo(1);
        assertThat(sessions).isEqualTo(1);
        assertThat(components).isEqualTo(1);
        assertThat(sendRejected).isEqualTo(1);
        assertThat(dppHash).isEqualTo(1);
        assertThat(retryCount).isEqualTo(1);
        assertThat(migrationVersion).isEqualTo(12);
    }

    private static int columnCount(JdbcTemplate jdbc, String table, String column) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM information_schema.columns"
                        + " WHERE table_name = ? AND column_name = ?",
                Integer.class,
                table,
                column);
    }
}
