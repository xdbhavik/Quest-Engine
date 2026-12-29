package com.questengine.planning;

import java.sql.SQLException;
import java.sql.SQLRecoverableException;
import java.sql.SQLTransientException;
import org.hibernate.TransactionException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.transaction.CannotCreateTransactionException;

/** Tells a database failure that may pass from one that will happen again. */
final class DatabaseFailures {

    private DatabaseFailures() {
    }

    static boolean isTransient(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof TransientDataAccessException || cause instanceof RecoverableDataAccessException
                    || cause instanceof DataAccessResourceFailureException
                    || cause instanceof CannotCreateTransactionException
                    || cause instanceof SQLTransientException || cause instanceof SQLRecoverableException) {
                return true;
            }
            if (cause instanceof SQLException sql && sql.getSQLState() != null
                    // Connection lost, rolled back by the database, out of resources, shutting down, lock not free,
                    // a read-only server, as after a failover, or a transaction the database ended for its age.
                    && sql.getSQLState().matches("(08|40|53|57).*|55P03|25006|25P0[34]")) {
                return true;
            }
            // The connection broke earlier in the transaction. The pool then refuses the rollback without a state, and
            // that failure replaces the first one.
            if (cause instanceof TransactionException && cause.getCause() instanceof SQLException sql
                    && sql.getSQLState() == null) {
                return true;
            }
        }
        return false;
    }
}
