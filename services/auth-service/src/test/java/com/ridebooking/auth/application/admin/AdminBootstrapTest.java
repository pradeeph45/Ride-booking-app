package com.ridebooking.auth.application.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ridebooking.auth.application.admin.AdminBootstrap.Outcome;
import com.ridebooking.auth.domain.PasswordHasher;
import com.ridebooking.auth.domain.Role;
import com.ridebooking.auth.domain.User;
import com.ridebooking.auth.domain.UserRepository;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** The first admin is an existing, verified account named by the operator; nothing else can become one here. */
class AdminBootstrapTest {

    final UserRepository users = mock(UserRepository.class);
    final PasswordHasher hasher = new PasswordHasher() {
        @Override public String hash(String raw) { return "hashed:" + raw; }
        @Override public boolean matches(String raw, String hash) { return hash.equals("hashed:" + raw); }
    };

    private AdminBootstrap bootstrap(String email) {
        return new AdminBootstrap(users, new AdminBootstrapProperties(email));
    }

    private User rider(boolean verified) {
        User u = User.builder().email("boss@example.com").password("Str0ng-Passw0rd!", hasher).role(Role.RIDER).build();
        if (verified) {
            u.markEmailVerified();
        }
        return u;
    }

    @Test
    void doesNothingWhenNoEmailIsConfigured() {
        assertThat(bootstrap("").run()).isEqualTo(Outcome.DISABLED);
        assertThat(bootstrap("   ").run()).isEqualTo(Outcome.DISABLED);
        verify(users, never()).save(any());
    }

    @Test
    void promotesAVerifiedExistingAccount() {
        User u = rider(true);
        when(users.findByEmail("boss@example.com")).thenReturn(Optional.of(u));

        assertThat(bootstrap("  Boss@Example.com ").run()).isEqualTo(Outcome.PROMOTED);

        assertThat(u.getRole()).isEqualTo(Role.ADMIN);
        verify(users).save(u);
    }

    @Test
    void refusesAnUnverifiedAccountSoNobodyCanClaimAnAdminAddressFirst() {
        User u = rider(false);
        when(users.findByEmail("boss@example.com")).thenReturn(Optional.of(u));

        assertThat(bootstrap("boss@example.com").run()).isEqualTo(Outcome.EMAIL_NOT_VERIFIED);

        assertThat(u.getRole()).isEqualTo(Role.RIDER);
        verify(users, never()).save(any());
    }

    @Test
    void neverCreatesAnAccount() {
        when(users.findByEmail("boss@example.com")).thenReturn(Optional.empty());

        assertThat(bootstrap("boss@example.com").run()).isEqualTo(Outcome.NOT_FOUND);
        verify(users, never()).save(any());
    }

    @Test
    void isHarmlessToRunAgain() {
        User u = rider(true);
        u.grantAdmin();
        when(users.findByEmail("boss@example.com")).thenReturn(Optional.of(u));

        assertThat(bootstrap("boss@example.com").run()).isEqualTo(Outcome.ALREADY_ADMIN);
        verify(users, never()).save(any());
    }
}
