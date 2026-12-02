package com.ridebooking.auth.application.admin;

import com.ridebooking.auth.domain.Role;
import com.ridebooking.auth.domain.User;
import com.ridebooking.auth.domain.UserRepository;
import java.util.Locale;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Promotes one named, already-registered account to ADMIN when the service starts.
 *
 * <p>Safeguards: the account must exist (nothing is created, so no password is ever set here) and its email must be
 * verified, so nobody can claim an admin address first with an unverified sign-up and be promoted by it. Every
 * outcome is logged (by user id, not email) as an audit trail. Tokens issued before the promotion still say their
 * old role; the person has to log in again to get an admin token.
 */
@Component
public class AdminBootstrap {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);

    public enum Outcome { DISABLED, NOT_FOUND, EMAIL_NOT_VERIFIED, ACCOUNT_DISABLED, ALREADY_ADMIN, PROMOTED }

    private final UserRepository users;
    private final AdminBootstrapProperties props;

    public AdminBootstrap(UserRepository users, AdminBootstrapProperties props) {
        this.users = users;
        this.props = props;
    }

    @EventListener(ApplicationReadyEvent.class)
    void onStartup() {
        try {
            run();
        } catch (RuntimeException e) {
            log.error("Admin bootstrap failed; the service keeps running without it", e);
        }
    }

    @Transactional
    public Outcome run() {
        String email = props.bootstrapEmail() == null ? "" : props.bootstrapEmail().strip().toLowerCase(Locale.ROOT);
        if (email.isEmpty()) {
            return Outcome.DISABLED;
        }
        Optional<User> found = users.findByEmail(email);
        if (found.isEmpty()) {
            log.warn("Admin bootstrap: no account exists for the configured address; sign up first, then restart");
            return Outcome.NOT_FOUND;
        }
        User user = found.get();
        if (user.getRole() == Role.ADMIN) {
            return Outcome.ALREADY_ADMIN;
        }
        if (!user.isEmailVerified()) {
            log.warn("Admin bootstrap: account {} has not verified its email; not promoting", user.getId());
            return Outcome.EMAIL_NOT_VERIFIED;
        }
        if (!user.isEnabled()) {
            log.warn("Admin bootstrap: account {} is disabled; not promoting", user.getId());
            return Outcome.ACCOUNT_DISABLED;
        }
        user.grantAdmin();
        users.save(user);
        log.warn("Admin bootstrap: account {} was promoted to ADMIN (previous role tokens stay valid until they expire)", user.getId());
        return Outcome.PROMOTED;
    }
}
