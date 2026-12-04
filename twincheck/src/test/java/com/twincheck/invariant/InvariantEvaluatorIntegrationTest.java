package com.twincheck.invariant;

import com.twincheck.config.InvariantConfig;
import com.twincheck.db.PostgresFixture;
import com.twincheck.db.PostgresFixtureIntegrationTest;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class InvariantEvaluatorIntegrationTest {
    @Test
    void classifiesEquivalentViolationDifferenceAndInconclusive() throws Exception {
        try (PostgresFixture fixture = new PostgresFixture()) {
            fixture.start("postgres:16", PostgresFixtureIntegrationTest.scripts());
            String oldJdbc = fixture.jdbcUrl(PostgresFixture.OLD);
            String newJdbc = fixture.jdbcUrl(PostgresFixture.NEW);

            InvariantEvaluator eval = new InvariantEvaluator();
            InvariantConfig balance = inv("account_balance_non_negative", "SELECT id FROM accounts WHERE balance < 0");

            // equivalent pass
            InvariantEvaluation eq = eval.evaluate(balance, oldJdbc, newJdbc, "bank", "bank");
            assertThat(eq.getClassification()).isEqualTo("EQUIVALENT_BEHAVIOUR");

            // violation on new only
            try (Connection c = DriverManager.getConnection(newJdbc, "bank", "bank"); Statement st = c.createStatement()) {
                st.execute("UPDATE accounts SET balance = -1 WHERE id = 1");
            }
            InvariantEvaluation viol = eval.evaluate(balance, oldJdbc, newJdbc, "bank", "bank");
            assertThat(viol.getClassification()).isEqualTo("INVARIANT_VIOLATION");
            assertThat(viol.getNewVersion().isPassed()).isFalse();

            // violation on both
            try (Connection c = DriverManager.getConnection(oldJdbc, "bank", "bank"); Statement st = c.createStatement()) {
                st.execute("UPDATE accounts SET balance = -2 WHERE id = 1");
            }
            InvariantEvaluation both = eval.evaluate(balance, oldJdbc, newJdbc, "bank", "bank");
            assertThat(both.getClassification()).isEqualTo("INVARIANT_VIOLATION");

            // behavioural difference (old bad, new good)
            try (Connection c = DriverManager.getConnection(newJdbc, "bank", "bank"); Statement st = c.createStatement()) {
                st.execute("UPDATE accounts SET balance = 10 WHERE id = 1");
            }
            InvariantEvaluation diff = eval.evaluate(balance, oldJdbc, newJdbc, "bank", "bank");
            assertThat(diff.getClassification()).isEqualTo("BEHAVIOURAL_DIFFERENCE");

            // inconclusive
            InvariantConfig bad = inv("bad_sql", "SELECT * FROM table_does_not_exist");
            InvariantEvaluation inc = eval.evaluate(bad, oldJdbc, newJdbc, "bank", "bank");
            assertThat(inc.getClassification()).isEqualTo("INCONCLUSIVE");
        }
    }

    private InvariantConfig inv(String name, String sql) {
        InvariantConfig c = new InvariantConfig();
        c.setName(name); c.setSql(sql); c.setSeverity("CRITICAL"); c.setCondition("zero_rows");
        return c;
    }
}
