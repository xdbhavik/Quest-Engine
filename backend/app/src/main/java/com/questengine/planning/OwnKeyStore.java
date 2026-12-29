package com.questengine.planning;

import com.questengine.planning.KeyCipher.Sealed;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Every statement on the table of users' provider keys. What goes in and comes out is encrypted. */
@Repository
class OwnKeyStore {

    /** What the provider made of a key when it was last used. It does not stop the key from being tried again. */
    enum Status {
        ACTIVE, REFUSED, NO_CREDIT
    }

    /** All that may be told about a key. */
    record Entry(AiProvider provider, Instant checkedAt, Status status) {
    }

    /** A key as it is stored, with the owner that the row names. */
    record Stored(UUID id, UUID owner, AiProvider provider, Sealed sealed) {
    }

    private final JdbcClient jdbc;

    OwnKeyStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** How often the user has saved or removed a key for the provider. */
    long changes(UUID owner, AiProvider provider) {
        return jdbc.sql("SELECT changes FROM user_key_changes WHERE user_id = ? AND provider = ?")
                .params(owner, provider.name())
                .query(Long.class)
                .optional()
                .orElse(0L);
    }

    /**
     * Saves a key that its provider has just accepted, in place of any that the user had for the provider. Empty, and
     * nothing is saved, if the user has saved or removed one since.
     *
     * @param seen what {@link #changes} said before the provider was asked
     */
    @Transactional
    Optional<Entry> save(UUID owner, AiProvider provider, Sealed sealed, long seen) {
        lockOwner(owner);
        // Of two at once the second waits here for the first, and then sees its change.
        int counted = jdbc.sql("""
                        INSERT INTO user_key_changes AS c (user_id, provider) VALUES (:user, :provider)
                        ON CONFLICT (user_id, provider) DO UPDATE SET changes = c.changes + 1 WHERE c.changes = :seen
                        """)
                .param("user", owner)
                .param("provider", provider.name())
                .param("seen", seen)
                .update();
        if (counted == 0) {
            return Optional.empty();
        }
        return Optional.of(jdbc.sql("""
                        INSERT INTO user_api_keys (user_id, provider, ciphertext, nonce, secret_version)
                        VALUES (:user, :provider, :ciphertext, :nonce, :version)
                        ON CONFLICT (user_id, provider) DO UPDATE
                        SET ciphertext = excluded.ciphertext, nonce = excluded.nonce,
                            secret_version = excluded.secret_version, status = 'ACTIVE', checked_at = now(),
                            updated_at = now()
                        RETURNING provider, checked_at, status
                        """)
                .param("user", owner)
                .param("provider", provider.name())
                .param("ciphertext", sealed.ciphertext())
                .param("nonce", sealed.nonce())
                .param("version", sealed.secretVersion())
                .query(OwnKeyStore::entry)
                .single());
    }

    List<Entry> list(UUID owner) {
        return jdbc.sql("SELECT provider, checked_at, status FROM user_api_keys WHERE user_id = ? ORDER BY provider")
                .param(owner)
                .query(OwnKeyStore::entry)
                .list();
    }

    /**
     * The key of the user whom the job row names, whoever asked for it. Empty if they have none for this provider, if
     * the job is not paid for with it, or if this worker no longer holds the job.
     */
    Optional<Stored> findForJob(UUID job, UUID worker, AiProvider provider) {
        return jdbc.sql("""
                        SELECT k.id, j.user_id, k.provider, k.secret_version, k.nonce, k.ciphertext
                        FROM generation_jobs j JOIN user_api_keys k ON k.user_id = j.user_id
                        WHERE j.id = :job AND j.key_source = 'OWN' AND j.status = 'RUNNING' AND j.lease_owner = :worker
                          AND k.provider = :provider
                        """)
                .param("job", job)
                .param("worker", worker)
                .param("provider", provider.name())
                .query(OwnKeyStore::stored)
                .optional();
    }

    boolean has(UUID owner, AiProvider provider) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM user_api_keys WHERE user_id = ? AND provider = ?)")
                .params(owner, provider.name())
                .query(Boolean.class)
                .single();
    }

    /** Only the key that was used: one that has replaced it meanwhile says nothing about this. */
    void mark(Stored used, Status status) {
        jdbc.sql("""
                        UPDATE user_api_keys SET status = :status, updated_at = now()
                        WHERE id = :id AND nonce = :nonce AND status <> :status
                        """)
                .param("status", status.name())
                .param("id", used.id())
                .param("nonce", used.sealed().nonce())
                .update();
    }

    /** Also stops a key that is being checked at this moment from being saved. */
    @Transactional
    void remove(UUID owner, AiProvider provider) {
        lockOwner(owner);
        jdbc.sql("""
                        INSERT INTO user_key_changes AS c (user_id, provider) VALUES (?, ?)
                        ON CONFLICT (user_id, provider) DO UPDATE SET changes = c.changes + 1
                        """)
                .params(owner, provider.name())
                .update();
        jdbc.sql("DELETE FROM user_api_keys WHERE user_id = ? AND provider = ?")
                .params(owner, provider.name())
                .update();
    }

    /** The user's row comes first, as when the account is deleted, or the two could wait for each other. */
    private void lockOwner(UUID owner) {
        jdbc.sql("SELECT id FROM users WHERE id = ? FOR KEY SHARE").param(owner).query(UUID.class).optional();
    }

    /** Up to {@code limit} keys, in order of ID and after this one, that a secret before this version encrypted. */
    List<Stored> encryptedBefore(int version, UUID after, int limit) {
        return jdbc.sql("""
                        SELECT * FROM user_api_keys WHERE secret_version < :version AND id > :after
                        ORDER BY id LIMIT :limit
                        """)
                .param("version", version)
                .param("after", after)
                .param("limit", limit)
                .query(OwnKeyStore::stored)
                .list();
    }

    /** How many keys still need each secret before this version. */
    SortedMap<Integer, Integer> countBefore(int version) {
        SortedMap<Integer, Integer> counts = new TreeMap<>();
        jdbc.sql("""
                        SELECT secret_version, count(*) AS keys FROM user_api_keys WHERE secret_version < ?
                        GROUP BY secret_version
                        """)
                .param(version)
                .query((RowCallbackHandler) row -> counts.put(row.getInt("secret_version"), row.getInt("keys")));
        return counts;
    }

    /** Puts the same key back under another secret. False if it was replaced or removed meanwhile, which stands. */
    boolean reseal(Stored old, Sealed sealed) {
        return jdbc.sql("""
                        UPDATE user_api_keys
                        SET ciphertext = :ciphertext, nonce = :nonce, secret_version = :version, updated_at = now()
                        WHERE id = :id AND nonce = :old
                        """)
                .param("ciphertext", sealed.ciphertext())
                .param("nonce", sealed.nonce())
                .param("version", sealed.secretVersion())
                .param("id", old.id())
                .param("old", old.sealed().nonce())
                .update() == 1;
    }

    private static Entry entry(ResultSet row, int number) throws SQLException {
        return new Entry(AiProvider.valueOf(row.getString("provider")), row.getTimestamp("checked_at").toInstant(),
                Status.valueOf(row.getString("status")));
    }

    private static Stored stored(ResultSet row, int number) throws SQLException {
        return new Stored(row.getObject("id", UUID.class), row.getObject("user_id", UUID.class),
                AiProvider.valueOf(row.getString("provider")),
                new Sealed(row.getInt("secret_version"), row.getBytes("nonce"), row.getBytes("ciphertext")));
    }
}
