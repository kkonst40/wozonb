package com.example.seller.application;

import com.example.seller.domain.SellerEntity;
import com.example.seller.domain.SellerRefreshSessionEntity;
import com.example.seller.repository.SellerRefreshSessionRepository;
import com.example.seller.repository.SellerRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SellerAuthServiceTest {

    private static final UUID SELLER_ID = UUID.fromString("77777777-7777-4777-8777-777777777777");
    private static final UUID SESSION_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID OLD_TOKEN_ID = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID NEW_TOKEN_ID = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final Instant NOW = Instant.parse("2026-12-10T12:00:00Z");
    private static final String OLD_PASSWORD = "secret123";
    private static final String NEW_PASSWORD = "new-secret456";

    private final SellerRepository sellerRepository = mock(SellerRepository.class);
    private final SellerRefreshSessionRepository sessionRepository =
            mock(SellerRefreshSessionRepository.class);
    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder(4);
    private final SellerAuthService service = new SellerAuthService(
            sellerRepository,
            sessionRepository,
            passwordEncoder
    );

    @Test
    void authenticatesWithNormalizedEmailAndReturnsProfile() {
        SellerEntity seller = seller(OLD_PASSWORD);
        when(sellerRepository.findByEmail("demo@example.com")).thenReturn(Optional.of(seller));

        SellerAuthResult result = service.authenticate(
                new AuthenticateSellerCommand("  DEMO@Example.COM ", OLD_PASSWORD)
        );

        assertEquals(SELLER_ID, result.sellerId());
        assertEquals("Demo Shop", result.name());
        assertEquals("demo@example.com", result.email());
        assertEquals(NOW, result.createdAt());
        assertEquals(NOW, result.updatedAt());
        assertEquals(0L, result.authVersion());
    }

    @Test
    void rejectsWrongPasswordWithGenericCredentialsError() {
        SellerEntity seller = seller(OLD_PASSWORD);
        when(sellerRepository.findByEmail("demo@example.com")).thenReturn(Optional.of(seller));

        InvalidCredentialsException exception = assertThrows(
                InvalidCredentialsException.class,
                () -> service.authenticate(new AuthenticateSellerCommand(
                        "demo@example.com",
                        "wrong-password"
                ))
        );
        assertEquals("Invalid credentials", exception.getMessage());
    }

    @Test
    void rejectsUnknownEmailAfterDummyBcryptCheck() {
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        when(encoder.encode(anyString())).thenReturn("dummy-hash");
        when(encoder.matches(anyString(), eq("dummy-hash"))).thenReturn(false);
        when(sellerRepository.findByEmail("missing@example.com")).thenReturn(Optional.empty());
        SellerAuthService mockService = new SellerAuthService(
                sellerRepository,
                sessionRepository,
                encoder
        );

        InvalidCredentialsException exception = assertThrows(
                InvalidCredentialsException.class,
                () -> mockService.authenticate(
                        new AuthenticateSellerCommand(" Missing@Example.com ", OLD_PASSWORD)
                )
        );

        assertEquals("Invalid credentials", exception.getMessage());
        verify(encoder).matches(OLD_PASSWORD, "dummy-hash");
    }

    @Test
    void rejectsInvalidOrOverlongPasswordWithoutThrowingBcryptError() {
        SellerEntity seller = seller(OLD_PASSWORD);
        when(sellerRepository.findByEmail("demo@example.com")).thenReturn(Optional.of(seller));

        assertThrows(
                InvalidCredentialsException.class,
                () -> service.authenticate(new AuthenticateSellerCommand(
                        "demo@example.com",
                        null
                ))
        );
        assertThrows(
                InvalidCredentialsException.class,
                () -> service.authenticate(new AuthenticateSellerCommand(
                        "demo@example.com",
                        "a".repeat(73)
                ))
        );
    }

    @Test
    void changesPasswordBumpsAuthVersionAndRevokesAllSellerSessions() {
        SellerEntity seller = seller(OLD_PASSWORD);
        when(sellerRepository.findById(SELLER_ID)).thenReturn(Optional.of(seller));
        when(sellerRepository.saveAndFlush(seller)).thenReturn(seller);

        service.changePassword(
                SELLER_ID,
                new ChangePasswordCommand(OLD_PASSWORD, NEW_PASSWORD)
        );

        assertTrue(passwordEncoder.matches(NEW_PASSWORD, seller.getPasswordHash()));
        assertFalse(passwordEncoder.matches(OLD_PASSWORD, seller.getPasswordHash()));
        assertEquals(1L, seller.getAuthVersion());
        assertTrue(seller.getUpdatedAt().isAfter(NOW));
        verify(sellerRepository).saveAndFlush(seller);
        verify(sessionRepository).revokeAllBySellerId(eq(SELLER_ID), any(Instant.class));
    }

    @Test
    void rejectsPasswordChangeForUnknownSeller() {
        when(sellerRepository.findById(SELLER_ID)).thenReturn(Optional.empty());

        assertThrows(
                SellerNotFoundException.class,
                () -> service.changePassword(
                        SELLER_ID,
                        new ChangePasswordCommand(OLD_PASSWORD, NEW_PASSWORD)
                )
        );
        verify(sellerRepository, never()).saveAndFlush(any());
        verify(sessionRepository, never()).revokeAllBySellerId(any(), any());
    }

    @Test
    void rejectsPasswordChangeWithWrongCurrentPassword() {
        SellerEntity seller = seller(OLD_PASSWORD);
        when(sellerRepository.findById(SELLER_ID)).thenReturn(Optional.of(seller));

        assertThrows(
                InvalidCurrentPasswordException.class,
                () -> service.changePassword(
                        SELLER_ID,
                        new ChangePasswordCommand("wrong-password", NEW_PASSWORD)
                )
        );
        assertEquals(0L, seller.getAuthVersion());
        verify(sellerRepository, never()).saveAndFlush(any());
        verify(sessionRepository, never()).revokeAllBySellerId(any(), any());
    }

    @Test
    void rejectsPasswordChangeViolatingPolicy() {
        SellerEntity seller = seller(OLD_PASSWORD);
        when(sellerRepository.findById(SELLER_ID)).thenReturn(Optional.of(seller));

        assertThrows(
                InvalidSellerException.class,
                () -> service.changePassword(
                        SELLER_ID,
                        new ChangePasswordCommand(OLD_PASSWORD, "short")
                )
        );
        assertThrows(
                InvalidSellerException.class,
                () -> service.changePassword(
                        SELLER_ID,
                        new ChangePasswordCommand(OLD_PASSWORD, "a".repeat(73))
                )
        );
        assertEquals(0L, seller.getAuthVersion());
        verify(sellerRepository, never()).saveAndFlush(any());
        verify(sessionRepository, never()).revokeAllBySellerId(any(), any());
    }

    @Test
    void createsAuthSession() {
        SellerEntity seller = seller(OLD_PASSWORD);
        when(sellerRepository.findById(SELLER_ID)).thenReturn(Optional.of(seller));
        when(sessionRepository.saveAndFlush(any(SellerRefreshSessionEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        Instant expiresAt = Instant.now().plusSeconds(3600);

        service.createAuthSession(new CreateAuthSessionCommand(
                SELLER_ID,
                SESSION_ID,
                OLD_TOKEN_ID,
                0L,
                expiresAt
        ));

        ArgumentCaptor<SellerRefreshSessionEntity> captor =
                ArgumentCaptor.forClass(SellerRefreshSessionEntity.class);
        verify(sessionRepository).saveAndFlush(captor.capture());
        SellerRefreshSessionEntity saved = captor.getValue();
        assertEquals(OLD_TOKEN_ID, saved.getTokenId());
        assertEquals(SESSION_ID, saved.getSessionId());
        assertEquals(SELLER_ID, saved.getSellerId());
        assertEquals(0L, saved.getAuthVersion());
        assertEquals(expiresAt, saved.getExpiresAt());
        assertNotNull(saved.getCreatedAt());
        assertNull(saved.getRevokedAt());
    }

    @Test
    void rejectsAuthSessionCreationForUnknownSeller() {
        when(sellerRepository.findById(SELLER_ID)).thenReturn(Optional.empty());

        assertThrows(
                SellerNotFoundException.class,
                () -> service.createAuthSession(new CreateAuthSessionCommand(
                        SELLER_ID,
                        SESSION_ID,
                        OLD_TOKEN_ID,
                        0L,
                        Instant.now().plusSeconds(3600)
                ))
        );
        verify(sessionRepository, never()).saveAndFlush(any());
    }

    @Test
    void rejectsAuthSessionCreationOnVersionMismatch() {
        SellerEntity seller = seller(OLD_PASSWORD);
        when(sellerRepository.findById(SELLER_ID)).thenReturn(Optional.of(seller));

        assertThrows(
                InvalidCredentialsException.class,
                () -> service.createAuthSession(new CreateAuthSessionCommand(
                        SELLER_ID,
                        SESSION_ID,
                        OLD_TOKEN_ID,
                        5L,
                        Instant.now().plusSeconds(3600)
                ))
        );
        verify(sessionRepository, never()).saveAndFlush(any());
    }

    @Test
    void rejectsAuthSessionCreationWithPastExpiry() {
        SellerEntity seller = seller(OLD_PASSWORD);
        when(sellerRepository.findById(SELLER_ID)).thenReturn(Optional.of(seller));

        assertThrows(
                InvalidSellerException.class,
                () -> service.createAuthSession(new CreateAuthSessionCommand(
                        SELLER_ID,
                        SESSION_ID,
                        OLD_TOKEN_ID,
                        0L,
                        Instant.now().minusSeconds(1)
                ))
        );
        verify(sessionRepository, never()).saveAndFlush(any());
    }

    @Test
    void rotatesAuthSessionAndReturnsCurrentProfile() {
        SellerEntity seller = seller(OLD_PASSWORD);
        SellerRefreshSessionEntity oldSession = session(OLD_TOKEN_ID, 0L, Instant.now().plusSeconds(3600), null);
        when(sessionRepository.findByTokenIdForUpdate(OLD_TOKEN_ID))
                .thenReturn(Optional.of(oldSession));
        when(sellerRepository.findById(SELLER_ID)).thenReturn(Optional.of(seller));
        when(sessionRepository.saveAndFlush(any(SellerRefreshSessionEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        Instant newExpiresAt = Instant.now().plusSeconds(7200);

        SellerAuthResult result = service.rotateAuthSession(new RotateAuthSessionCommand(
                SELLER_ID,
                SESSION_ID,
                OLD_TOKEN_ID,
                NEW_TOKEN_ID,
                0L,
                newExpiresAt
        ));

        assertEquals(SELLER_ID, result.sellerId());
        assertEquals(0L, result.authVersion());
        assertNotNull(oldSession.getRevokedAt());
        verify(sessionRepository).save(oldSession);
        ArgumentCaptor<SellerRefreshSessionEntity> captor =
                ArgumentCaptor.forClass(SellerRefreshSessionEntity.class);
        verify(sessionRepository).saveAndFlush(captor.capture());
        SellerRefreshSessionEntity replacement = captor.getValue();
        assertEquals(NEW_TOKEN_ID, replacement.getTokenId());
        assertEquals(SESSION_ID, replacement.getSessionId());
        assertEquals(SELLER_ID, replacement.getSellerId());
        assertEquals(0L, replacement.getAuthVersion());
        assertEquals(newExpiresAt, replacement.getExpiresAt());
        assertNotNull(replacement.getCreatedAt());
        assertNull(replacement.getRevokedAt());
    }

    @Test
    void rejectsRotationForMissingOrMismatchedToken() {
        when(sessionRepository.findByTokenIdForUpdate(OLD_TOKEN_ID))
                .thenReturn(Optional.empty());
        assertThrows(
                InvalidRefreshTokenException.class,
                () -> service.rotateAuthSession(new RotateAuthSessionCommand(
                        SELLER_ID,
                        SESSION_ID,
                        OLD_TOKEN_ID,
                        NEW_TOKEN_ID,
                        0L,
                        Instant.now().plusSeconds(3600)
                ))
        );

        SellerRefreshSessionEntity oldSession = session(
                OLD_TOKEN_ID,
                0L,
                Instant.now().plusSeconds(3600),
                null
        );
        when(sessionRepository.findByTokenIdForUpdate(OLD_TOKEN_ID))
                .thenReturn(Optional.of(oldSession));
        assertThrows(
                InvalidRefreshTokenException.class,
                () -> service.rotateAuthSession(new RotateAuthSessionCommand(
                        UUID.randomUUID(),
                        SESSION_ID,
                        OLD_TOKEN_ID,
                        NEW_TOKEN_ID,
                        0L,
                        Instant.now().plusSeconds(3600)
                ))
        );
        verify(sessionRepository, never()).revokeAllBySellerIdAndSessionId(any(), any(), any());
        verify(sessionRepository, never()).saveAndFlush(any());
    }

    @Test
    void rejectsRotationReplayAndRevokesSessionFamily() {
        SellerRefreshSessionEntity oldSession = session(
                OLD_TOKEN_ID,
                0L,
                Instant.now().plusSeconds(3600),
                Instant.now().minusSeconds(10)
        );
        when(sessionRepository.findByTokenIdForUpdate(OLD_TOKEN_ID))
                .thenReturn(Optional.of(oldSession));

        assertThrows(
                InvalidRefreshTokenException.class,
                () -> service.rotateAuthSession(new RotateAuthSessionCommand(
                        SELLER_ID,
                        SESSION_ID,
                        OLD_TOKEN_ID,
                        NEW_TOKEN_ID,
                        0L,
                        Instant.now().plusSeconds(3600)
                ))
        );
        verify(sessionRepository).revokeAllBySellerIdAndSessionId(
                eq(SELLER_ID),
                eq(SESSION_ID),
                any(Instant.class)
        );
        verify(sessionRepository, never()).saveAndFlush(any());
    }

    @Test
    void rejectsExpiredRotationToken() {
        SellerRefreshSessionEntity oldSession = session(
                OLD_TOKEN_ID,
                0L,
                Instant.now().minusSeconds(1),
                null
        );
        when(sessionRepository.findByTokenIdForUpdate(OLD_TOKEN_ID))
                .thenReturn(Optional.of(oldSession));

        assertThrows(
                InvalidRefreshTokenException.class,
                () -> service.rotateAuthSession(new RotateAuthSessionCommand(
                        SELLER_ID,
                        SESSION_ID,
                        OLD_TOKEN_ID,
                        NEW_TOKEN_ID,
                        0L,
                        Instant.now().plusSeconds(3600)
                ))
        );
        verify(sessionRepository, never()).revokeAllBySellerId(any(), any());
        verify(sessionRepository, never()).saveAndFlush(any());
    }

    @Test
    void rejectsRotationOnAuthVersionMismatchAndRevokesAllSellerSessions() {
        SellerEntity seller = seller(OLD_PASSWORD);
        seller.changePassword(passwordEncoder.encode(NEW_PASSWORD), Instant.now());
        SellerRefreshSessionEntity oldSession = session(
                OLD_TOKEN_ID,
                0L,
                Instant.now().plusSeconds(3600),
                null
        );
        when(sessionRepository.findByTokenIdForUpdate(OLD_TOKEN_ID))
                .thenReturn(Optional.of(oldSession));
        when(sellerRepository.findById(SELLER_ID)).thenReturn(Optional.of(seller));

        assertThrows(
                InvalidRefreshTokenException.class,
                () -> service.rotateAuthSession(new RotateAuthSessionCommand(
                        SELLER_ID,
                        SESSION_ID,
                        OLD_TOKEN_ID,
                        NEW_TOKEN_ID,
                        0L,
                        Instant.now().plusSeconds(3600)
                ))
        );
        verify(sessionRepository).revokeAllBySellerId(eq(SELLER_ID), any(Instant.class));
        verify(sessionRepository, never()).saveAndFlush(any());
    }

    @Test
    void rejectsRotationForMissingSellerAndRevokesAllSellerSessions() {
        SellerRefreshSessionEntity oldSession = session(
                OLD_TOKEN_ID,
                0L,
                Instant.now().plusSeconds(3600),
                null
        );
        when(sessionRepository.findByTokenIdForUpdate(OLD_TOKEN_ID))
                .thenReturn(Optional.of(oldSession));
        when(sellerRepository.findById(SELLER_ID)).thenReturn(Optional.empty());

        assertThrows(
                InvalidRefreshTokenException.class,
                () -> service.rotateAuthSession(new RotateAuthSessionCommand(
                        SELLER_ID,
                        SESSION_ID,
                        OLD_TOKEN_ID,
                        NEW_TOKEN_ID,
                        0L,
                        Instant.now().plusSeconds(3600)
                ))
        );
        verify(sessionRepository).revokeAllBySellerId(eq(SELLER_ID), any(Instant.class));
        verify(sessionRepository, never()).saveAndFlush(any());
    }

    @Test
    void rejectsRotationWithPastNewExpiry() {
        assertThrows(
                InvalidSellerException.class,
                () -> service.rotateAuthSession(new RotateAuthSessionCommand(
                        SELLER_ID,
                        SESSION_ID,
                        OLD_TOKEN_ID,
                        NEW_TOKEN_ID,
                        0L,
                        Instant.now().minusSeconds(1)
                ))
        );
        verify(sessionRepository, never()).findByTokenIdForUpdate(any());
    }

    @Test
    void revokesSellerSession() {
        service.revokeAuthSession(new RevokeAuthSessionCommand(SELLER_ID, SESSION_ID));

        verify(sessionRepository).revokeAllBySellerIdAndSessionId(
                eq(SELLER_ID),
                eq(SESSION_ID),
                any(Instant.class)
        );
    }

    @Test
    void authStateRequiresExistingSellerMatchingVersionAndActiveSession() {
        SellerEntity seller = seller(OLD_PASSWORD);
        when(sellerRepository.findById(SELLER_ID)).thenReturn(Optional.of(seller));
        when(sessionRepository
                .existsBySellerIdAndSessionIdAndAuthVersionAndRevokedAtIsNullAndExpiresAtAfter(
                        eq(SELLER_ID),
                        eq(SESSION_ID),
                        eq(0L),
                        any(Instant.class)
                ))
                .thenReturn(true);

        assertTrue(service.isAuthStateActive(new AuthStateCommand(SELLER_ID, SESSION_ID, 0L)));
        assertFalse(service.isAuthStateActive(new AuthStateCommand(SELLER_ID, SESSION_ID, 1L)));

        when(sessionRepository
                .existsBySellerIdAndSessionIdAndAuthVersionAndRevokedAtIsNullAndExpiresAtAfter(
                        eq(SELLER_ID),
                        eq(SESSION_ID),
                        eq(0L),
                        any(Instant.class)
                ))
                .thenReturn(false);
        assertFalse(service.isAuthStateActive(new AuthStateCommand(SELLER_ID, SESSION_ID, 0L)));
    }

    @Test
    void authStateIsFalseForUnknownSellerWithoutThrowing() {
        when(sellerRepository.findById(SELLER_ID)).thenReturn(Optional.empty());

        assertFalse(service.isAuthStateActive(new AuthStateCommand(SELLER_ID, SESSION_ID, 0L)));
        verify(sessionRepository, never())
                .existsBySellerIdAndSessionIdAndAuthVersionAndRevokedAtIsNullAndExpiresAtAfter(
                        any(),
                        any(),
                        anyLong(),
                        any()
                );
    }

    private SellerEntity seller(String password) {
        return new SellerEntity(
                SELLER_ID,
                "Demo Shop",
                "demo@example.com",
                passwordEncoder.encode(password),
                NOW
        );
    }

    private SellerRefreshSessionEntity session(
            UUID tokenId,
            long authVersion,
            Instant expiresAt,
            Instant revokedAt
    ) {
        SellerRefreshSessionEntity session = new SellerRefreshSessionEntity(
                tokenId,
                SESSION_ID,
                SELLER_ID,
                authVersion,
                expiresAt,
                NOW
        );
        if (revokedAt != null) {
            session.revoke(revokedAt);
        }
        return session;
    }
}
