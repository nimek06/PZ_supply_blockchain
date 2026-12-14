package pl.pz.supplyblockchain.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import pl.pz.supplyblockchain.application.auth.NewAuthSession;
import pl.pz.supplyblockchain.application.ports.AuthSessionRepository;
import pl.pz.supplyblockchain.application.ports.SiweMessagePort;
import pl.pz.supplyblockchain.application.ports.SiweVerification;
import pl.pz.supplyblockchain.application.ports.TokenHasher;
import pl.pz.supplyblockchain.domain.AuthChallenge;
import pl.pz.supplyblockchain.domain.AuthSession;
import pl.pz.supplyblockchain.domain.DomainException;
import pl.pz.supplyblockchain.domain.ErrorCode;

@SpringBootTest
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = ".+")
class AuthSessionIT {

    private static final String ADDRESS = "0x70997970c51812dc3a010c7d01b50e0d17dc79c8";
    private static final Instant NOW = Instant.ofEpochSecond(1800000000L);

    @Autowired
    private AuthService authService;

    @Autowired
    private AuthSessionRepository sessions;

    @Autowired
    private TokenHasher tokenHasher;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private SiweMessagePort siweMessagePort;

    @BeforeEach
    void clean() {
        jdbc.update("DELETE FROM auth_sessions");
        jdbc.update("DELETE FROM auth_challenges");
        when(siweMessagePort.createMessage(any()))
                .thenReturn("localhost wants you to sign in with your Ethereum account");
    }

    @Test
    void challengeConsumptionIsAtomicUnderConcurrentReplay() throws Exception {
        AuthChallenge challenge = authService.createChallenge(ADDRESS);
        when(siweMessagePort.verifyMessage(any(), eq("0xsig"), anyLong()))
                .thenReturn(new SiweVerification(
                        ADDRESS, challenge.domain(), challenge.nonce(), challenge.chainId(), true, true));

        List<Callable<Boolean>> attempts = List.of(
                () -> consume(challenge),
                () -> consume(challenge));
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Boolean>> results = attempts.stream()
                    .map(attempt -> executor.submit(() -> {
                        start.await();
                        return attempt.call();
                    }))
                    .toList();
            start.countDown();

            long accepted = 0;
            for (Future<Boolean> result : results) {
                if (result.get()) {
                    accepted++;
                }
            }
            assertThat(accepted).isEqualTo(1);
        } finally {
            executor.shutdownNow();
        }

        assertThatThrownBy(() -> authService.createSession(
                challenge.id(), challenge.message(), "0xsig"))
                .isInstanceOf(DomainException.class)
                .satisfies(e -> assertThat(((DomainException) e).code())
                        .isEqualTo(ErrorCode.CHALLENGE_USED_OR_EXPIRED));
    }

    @Test
    void expiredIdleAndRevokedSessionsAreRejectedAndLogoutRevokes() {
        String expiredToken = "expired-token";
        sessions.save(session(expiredToken, NOW.minusSeconds(1), NOW, null));

        String idleToken = "idle-token";
        sessions.save(session(idleToken, NOW.plusSeconds(3600), NOW.minusSeconds(1801), null));

        String revokedToken = "revoked-token";
        sessions.save(session(revokedToken, NOW.plusSeconds(3600), NOW, NOW.minusSeconds(1)));

        for (String token : List.of(expiredToken, idleToken, revokedToken)) {
            assertThatThrownBy(() -> authService.authenticateRequired("Bearer " + token))
                    .isInstanceOf(DomainException.class)
                    .satisfies(e -> assertThat(((DomainException) e).code())
                            .isEqualTo(ErrorCode.UNAUTHENTICATED));
        }

        String logoutToken = "logout-token";
        sessions.save(session(logoutToken, NOW.plusSeconds(3600), NOW, null));
        assertThat(authService.authenticateRequired("Bearer " + logoutToken)).isEqualTo(ADDRESS);

        authService.revoke("Bearer " + logoutToken);

        assertThatThrownBy(() -> authService.authenticateRequired("Bearer " + logoutToken))
                .isInstanceOf(DomainException.class)
                .satisfies(e -> assertThat(((DomainException) e).code())
                        .isEqualTo(ErrorCode.UNAUTHENTICATED));
    }

    private boolean consume(AuthChallenge challenge) {
        try {
            NewAuthSession session = authService.createSession(
                    challenge.id(), challenge.message(), "0xsig");
            return session != null;
        } catch (DomainException exception) {
            assertThat(exception.code()).isEqualTo(ErrorCode.CHALLENGE_USED_OR_EXPIRED);
            return false;
        }
    }

    private AuthSession session(
            String token, Instant expiresAt, Instant lastSeenAt, Instant revokedAt) {
        return new AuthSession(
                UUID.randomUUID(),
                tokenHasher.sha256Hex(token),
                ADDRESS,
                31337,
                NOW,
                expiresAt,
                1800,
                lastSeenAt,
                revokedAt);
    }
}
