package com.questengine.identity;

import com.questengine.shared.config.QuestEngineProperties;
import com.questengine.shared.error.ApiException;
import java.util.Map;
import java.util.UUID;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
class AccountService {

    private final UserRepository users;
    private final PasswordEncoder passwords;
    private final PolicyAcceptances policy;
    private final TransactionTemplate transaction;
    private final int defaultDailyBudget;
    /** Checked when no account matches, so an unknown email takes as long as a wrong password. */
    private final String unknownUserHash;

    AccountService(UserRepository users, PasswordEncoder passwords, PolicyAcceptances policy,
            TransactionTemplate transaction, QuestEngineProperties properties) {
        this.users = users;
        this.passwords = passwords;
        this.policy = policy;
        this.transaction = transaction;
        this.defaultDailyBudget = properties.dailyBudget().defaultMinutes();
        this.unknownUserHash = passwords.encode(UUID.randomUUID().toString());
    }

    /**
     * The unique keys decide duplicates, so two registrations at once cannot both succeed. While there is a policy in
     * force, the account and its acceptance are stored together or not at all.
     */
    void register(RegisterRequest request) {
        policy.requireCurrent(request.acceptedPolicyVersion());
        User user = new User(request.email(), request.username(), passwords.encode(request.password()),
                request.timezone() == null ? "UTC" : request.timezone(), defaultDailyBudget);
        try {
            // Opened after the slow hash, which needs no database connection.
            transaction.executeWithoutResult(status -> {
                users.saveAndFlush(user);
                if (request.acceptedPolicyVersion() != null) {
                    policy.record(user.id(), request.acceptedPolicyVersion());
                }
            });
        } catch (DataIntegrityViolationException ex) {
            throw duplicate(ex);
        }
    }

    User authenticate(LoginRequest request) {
        // The system account looks like no account, and takes as long to refuse.
        User user = users.findByEmail(request.email()).filter(found -> found.role() != Role.SYSTEM).orElse(null);
        boolean matches = passwords.matches(request.password(),
                user == null ? unknownUserHash : user.passwordHash());
        if (user == null || !matches) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS",
                    "The email or password is not correct.", Map.of());
        }
        return user;
    }

    User get(UUID id) {
        return users.findById(id).orElseThrow(AccountService::accountGone);
    }

    /** Locks the user row first, the order every other change to a user follows. */
    @Transactional
    User update(UUID id, UpdateMeRequest changes) {
        User user = users.lockById(id).orElseThrow(AccountService::accountGone);
        if (changes.timezone() != null) {
            user.changeTimezone(changes.timezone());
        }
        if (changes.dailyBudgetMinutes() != null) {
            user.changeDailyBudget(changes.dailyBudgetMinutes());
        }
        return user;
    }

    /** For a new version, and for an account made before there was a policy (task 2.2.8). */
    @Transactional
    User acceptPolicy(UUID id, int version) {
        User user = users.lockById(id).orElseThrow(AccountService::accountGone);
        policy.requireCurrent(version);
        policy.record(id, version);
        return user;
    }

    /** A session can outlive its account. It is then no longer a login. */
    private static AuthenticationException accountGone() {
        return new AuthenticationCredentialsNotFoundException("The account no longer exists");
    }

    /** Only the two expected duplicates become a conflict. Anything else is a bug and stays a 500. */
    private static RuntimeException duplicate(DataIntegrityViolationException ex) {
        String constraint = ex.getCause() instanceof ConstraintViolationException violation
                ? violation.getConstraintName()
                : null;
        return switch (String.valueOf(constraint)) {
            case "users_email_key" -> ApiException.conflict("That email is already registered.",
                    Map.of("field", "email"));
            case "users_username_key" -> ApiException.conflict("That username is already taken.",
                    Map.of("field", "username"));
            default -> ex;
        };
    }
}
