package com.questengine.planning;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.SQLException;
import java.sql.SQLTransientConnectionException;
import org.hibernate.TransactionException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.jpa.JpaSystemException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.TransactionSystemException;

/** Which failures are worth trying again. */
class DatabaseFailuresTest {

    @ParameterizedTest
    @ValueSource(strings = {"08006", "40001", "40P01", "53300", "57P01", "57014", "55P03", "25006", "25P03",
            "25P04"})
    void aStateThatMayPassIsTransientHoweverDeepItIs(String state) {
        SQLException cause = new SQLException("x", state);

        assertThat(DatabaseFailures.isTransient(cause)).isTrue();
        assertThat(DatabaseFailures.isTransient(new TransactionSystemException("commit", cause))).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"23505", "23503", "22P05", "42P01", "55000", "25001"})
    void aStateThatWillHappenAgainIsNot(String state) {
        assertThat(DatabaseFailures.isTransient(
                new DataIntegrityViolationException("x", new SQLException("x", state)))).isFalse();
    }

    @Test
    void aRollbackRefusedBecauseTheConnectionBrokeIsTransientAndARefusedCommitIsNot() {
        assertThat(DatabaseFailures.isTransient(new JpaSystemException(new TransactionException("rollback",
                new SQLException("Connection is closed"))))).isTrue();
        assertThat(DatabaseFailures.isTransient(new JpaSystemException(new TransactionException("commit",
                new SQLException("x", "23503"))))).isFalse();
    }

    @Test
    void noConnectionIsTransientAndAnOrdinaryFaultIsNot() {
        assertThat(DatabaseFailures.isTransient(new CannotCreateTransactionException("x",
                new SQLTransientConnectionException("pool empty")))).isTrue();
        assertThat(DatabaseFailures.isTransient(new CannotAcquireLockException("x"))).isTrue();
        assertThat(DatabaseFailures.isTransient(new IllegalStateException("x"))).isFalse();
        assertThat(DatabaseFailures.isTransient(new SQLException("no state"))).isFalse();
        assertThat(DatabaseFailures.isTransient(new StackOverflowError())).isFalse();
    }
}
