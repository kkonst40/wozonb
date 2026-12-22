package com.example.customer.application;

import com.example.customer.domain.CustomerEntity;
import com.example.customer.domain.CustomerRefreshSessionEntity;
import com.example.customer.repository.CustomerRefreshSessionRepository;
import com.example.customer.repository.CustomerRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class CustomerAuthServiceTest {

    private static final UUID CUSTOMER_ID = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final UUID SESSION_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID TOKEN_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID NEW_TOKEN_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID OTHER_ID = UUID.fromString("55555555-5555-5555-5555-555555555555");
    private static final Instant CREATED_AT = Instant.parse("2026-12-01T00:00:00Z");

    private final CustomerRepository customerRepository = mock(CustomerRepository.class);
    private final CustomerRefreshSessionRepository sessionRepository =
            mock(CustomerRefreshSessionRepository.class);
    private final PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
    private final CustomerService customerService = new CustomerService(
            customerRepository,
            sessionRepository,
            passwordEncoder,
            new CustomerMetrics(new SimpleMeterRegistry())
    );

    @Test
    void authenticateUnknownEmailPerformsDummyBcryptCheck() {
        when(customerRepository.findByEmail("unknown@example.com")).thenReturn(Optional.empty());
        when(passwordEncoder.matches(eq("wrong-password"), anyString())).thenReturn(false);

        assertThrows(
                InvalidCredentialsException.class,
                () -> customerService.authenticate(
                        new AuthenticateCustomerCommand("  Unknown@Example.com ", "wrong-password")
                )
        );

        ArgumentCaptor<String> hashCaptor = ArgumentCaptor.forClass(String.class);
        verify(passwordEncoder).matches(eq("wrong-password"), hashCaptor.capture());
        assertEquals(60, hashCaptor.getValue().length());
        assertTrue(hashCaptor.getValue().startsWith("$2"));
        verify(customerRepository, never()).saveAndFlush(any());
        verifyNoInteractions(sessionRepository);
    }

    @Test
    void authenticateWrongPasswordThrowsInvalidCredentials() {
        CustomerEntity customer = customer("stored-hash", 0);
        when(customerRepository.findByEmail("demo@example.com")).thenReturn(Optional.of(customer));
        when(passwordEncoder.matches("wrong", "stored-hash")).thenReturn(false);

        assertThrows(
                InvalidCredentialsException.class,
                () -> customerService.authenticate(
                        new AuthenticateCustomerCommand("demo@example.com", "wrong")
                )
        );

        verify(passwordEncoder).matches("wrong", "stored-hash");
    }

    @Test
    void authenticateReturnsProfileAndAuthVersion() {
        CustomerEntity customer = customer("stored-hash", 2);
        when(customerRepository.findByEmail("demo@example.com")).thenReturn(Optional.of(customer));
        when(passwordEncoder.matches("secret123", "stored-hash")).thenReturn(true);

        CustomerAuthResult result = customerService.authenticate(
                new AuthenticateCustomerCommand(" Demo@Example.com ", "secret123")
        );

        assertEquals(CUSTOMER_ID, result.customerId());
        assertEquals("demo@example.com", result.email());
        assertEquals("Demo", result.name());
        assertEquals(CREATED_AT, result.createdAt());
        assertEquals(2L, result.authVersion());
    }

    @Test
    void authenticateRejectsMalformedEmailWithoutRepositoryOrEncoder() {
        assertThrows(
                InvalidCustomerException.class,
                () -> customerService.authenticate(
                        new AuthenticateCustomerCommand("not-an-email", "secret123")
                )
        );
        verifyNoInteractions(customerRepository, passwordEncoder, sessionRepository);
    }

    @Test
    void changePasswordWrongCurrentPasswordDoesNotUpdateOrRevoke() {
        CustomerEntity customer = customer("old-hash", 0);
        when(customerRepository.findById(CUSTOMER_ID)).thenReturn(Optional.of(customer));
        when(passwordEncoder.matches("wrong", "old-hash")).thenReturn(false);

        assertThrows(
                InvalidCurrentPasswordException.class,
                () -> customerService.changePassword(
                        CUSTOMER_ID,
                        new ChangePasswordCommand("wrong", "newpass123")
                )
        );

        assertEquals("old-hash", customer.getPasswordHash());
        assertEquals(0L, customer.getAuthVersion());
        verify(passwordEncoder, never()).encode(anyString());
        verify(customerRepository, never()).saveAndFlush(any());
        verifyNoInteractions(sessionRepository);
    }

    @Test
    void changePasswordRejectsInvalidNewPasswordPolicy() {
        CustomerEntity customer = customer("old-hash", 0);
        when(customerRepository.findById(CUSTOMER_ID)).thenReturn(Optional.of(customer));
        when(passwordEncoder.matches("current", "old-hash")).thenReturn(true);

        assertThrows(
                InvalidCustomerException.class,
                () -> customerService.changePassword(
                        CUSTOMER_ID,
                        new ChangePasswordCommand("current", "12345")
                )
        );

        assertThrows(
                InvalidCustomerException.class,
                () -> customerService.changePassword(
                        CUSTOMER_ID,
                        new ChangePasswordCommand("current", "a".repeat(73))
                )
        );
        assertEquals("old-hash", customer.getPasswordHash());
        assertEquals(0L, customer.getAuthVersion());
        verify(passwordEncoder, never()).encode(anyString());
        verify(customerRepository, never()).saveAndFlush(any());
        verifyNoInteractions(sessionRepository);
    }

    @Test
    void changePasswordRejectsUnknownCustomer() {
        when(customerRepository.findById(CUSTOMER_ID)).thenReturn(Optional.empty());

        assertThrows(
                CustomerNotFoundException.class,
                () -> customerService.changePassword(
                        CUSTOMER_ID,
                        new ChangePasswordCommand("current", "newpass123")
                )
        );
        verifyNoInteractions(passwordEncoder, sessionRepository);
    }

    @Test
    void changePasswordUpdatesHashBumpsVersionAndRevokesAllSessions() {
        CustomerEntity customer = customer("old-hash", 0);
        when(customerRepository.findById(CUSTOMER_ID)).thenReturn(Optional.of(customer));
        when(passwordEncoder.matches("current", "old-hash")).thenReturn(true);
        when(passwordEncoder.encode("newpass123")).thenReturn("new-hash");

        customerService.changePassword(
                CUSTOMER_ID,
                new ChangePasswordCommand("current", "newpass123")
        );

        assertEquals("new-hash", customer.getPasswordHash());
        assertEquals(1L, customer.getAuthVersion());
        assertTrue(customer.getUpdatedAt().isAfter(CREATED_AT));
        verify(customerRepository).saveAndFlush(customer);
        ArgumentCaptor<Instant> revokedAt = ArgumentCaptor.forClass(Instant.class);
        verify(sessionRepository).revokeAllByCustomerId(eq(CUSTOMER_ID), revokedAt.capture());
        assertFalse(revokedAt.getValue().isBefore(customer.getUpdatedAt()));
    }

    @Test
    void createAuthSessionRejectsUnknownCustomer() {
        when(customerRepository.findById(CUSTOMER_ID)).thenReturn(Optional.empty());

        assertThrows(
                CustomerNotFoundException.class,
                () -> customerService.createAuthSession(new CreateAuthSessionCommand(
                        CUSTOMER_ID,
                        SESSION_ID,
                        TOKEN_ID,
                        0L,
                        Instant.now().plusSeconds(60)
                ))
        );
        verifyNoInteractions(sessionRepository);
    }

    @Test
    void createAuthSessionRejectsVersionMismatch() {
        when(customerRepository.findById(CUSTOMER_ID))
                .thenReturn(Optional.of(customer("hash", 1)));

        assertThrows(
                InvalidCredentialsException.class,
                () -> customerService.createAuthSession(new CreateAuthSessionCommand(
                        CUSTOMER_ID,
                        SESSION_ID,
                        TOKEN_ID,
                        0L,
                        Instant.now().plusSeconds(60)
                ))
        );
        verifyNoInteractions(sessionRepository);
    }

    @Test
    void createAuthSessionValidatesExpiryAndRequiredFields() {
        when(customerRepository.findById(CUSTOMER_ID))
                .thenReturn(Optional.of(customer("hash", 0)));

        assertThrows(
                InvalidCustomerException.class,
                () -> customerService.createAuthSession(new CreateAuthSessionCommand(
                        CUSTOMER_ID,
                        SESSION_ID,
                        TOKEN_ID,
                        0L,
                        Instant.now().minusSeconds(1)
                ))
        );
        assertThrows(
                InvalidCustomerException.class,
                () -> customerService.createAuthSession(new CreateAuthSessionCommand(
                        CUSTOMER_ID,
                        SESSION_ID,
                        TOKEN_ID,
                        0L,
                        null
                ))
        );
        assertThrows(
                InvalidCustomerException.class,
                () -> customerService.createAuthSession(new CreateAuthSessionCommand(
                        CUSTOMER_ID,
                        SESSION_ID,
                        TOKEN_ID,
                        null,
                        Instant.now().plusSeconds(60)
                ))
        );
        assertThrows(
                InvalidCustomerException.class,
                () -> customerService.createAuthSession(new CreateAuthSessionCommand(
                        null,
                        SESSION_ID,
                        TOKEN_ID,
                        0L,
                        Instant.now().plusSeconds(60)
                ))
        );
        verifyNoInteractions(sessionRepository);
    }

    @Test
    void createAuthSessionStoresRow() {
        when(customerRepository.findById(CUSTOMER_ID))
                .thenReturn(Optional.of(customer("hash", 0)));
        Instant expiresAt = Instant.now().plusSeconds(60);

        customerService.createAuthSession(new CreateAuthSessionCommand(
                CUSTOMER_ID,
                SESSION_ID,
                TOKEN_ID,
                0L,
                expiresAt
        ));

        ArgumentCaptor<CustomerRefreshSessionEntity> captor =
                ArgumentCaptor.forClass(CustomerRefreshSessionEntity.class);
        verify(sessionRepository).saveAndFlush(captor.capture());
        CustomerRefreshSessionEntity saved = captor.getValue();
        assertEquals(TOKEN_ID, saved.getTokenId());
        assertEquals(SESSION_ID, saved.getSessionId());
        assertEquals(CUSTOMER_ID, saved.getCustomerId());
        assertEquals(0L, saved.getAuthVersion());
        assertEquals(expiresAt, saved.getExpiresAt());
        assertNull(saved.getRevokedAt());
        assertTrue(saved.getCreatedAt().isBefore(expiresAt));
    }

    @Test
    void rotateAuthSessionRotatesTokenAtomically() {
        Instant oldExpiry = Instant.now().plusSeconds(60);
        Instant newExpiry = Instant.now().plusSeconds(120);
        CustomerRefreshSessionEntity oldSession = session(
                TOKEN_ID, SESSION_ID, CUSTOMER_ID, 0, oldExpiry, null
        );
        when(sessionRepository.findByTokenIdForUpdate(TOKEN_ID))
                .thenReturn(Optional.of(oldSession));
        when(customerRepository.findById(CUSTOMER_ID))
                .thenReturn(Optional.of(customer("hash", 0)));
        when(sessionRepository.saveAndFlush(any(CustomerRefreshSessionEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        CustomerAuthResult result = customerService.rotateAuthSession(
                new RotateAuthSessionCommand(
                        CUSTOMER_ID,
                        SESSION_ID,
                        TOKEN_ID,
                        NEW_TOKEN_ID,
                        0L,
                        newExpiry
                )
        );

        assertEquals(CUSTOMER_ID, result.customerId());
        assertEquals("demo@example.com", result.email());
        assertEquals(0L, result.authVersion());
        assertTrue(oldSession.getRevokedAt() != null);
        assertFalse(oldSession.getRevokedAt().isAfter(Instant.now()));

        ArgumentCaptor<CustomerRefreshSessionEntity> captor =
                ArgumentCaptor.forClass(CustomerRefreshSessionEntity.class);
        verify(sessionRepository, org.mockito.Mockito.times(2)).saveAndFlush(captor.capture());
        List<CustomerRefreshSessionEntity> saved = captor.getAllValues();
        CustomerRefreshSessionEntity rotated = saved.get(1);
        assertEquals(NEW_TOKEN_ID, rotated.getTokenId());
        assertEquals(SESSION_ID, rotated.getSessionId());
        assertEquals(CUSTOMER_ID, rotated.getCustomerId());
        assertEquals(0L, rotated.getAuthVersion());
        assertEquals(newExpiry, rotated.getExpiresAt());
        assertNull(rotated.getRevokedAt());
        assertTrue(rotated.getCreatedAt().isBefore(newExpiry));
        verify(sessionRepository, never()).revokeAllByCustomerId(any(), any());
        verify(sessionRepository, never()).revokeAllByCustomerIdAndSessionId(any(), any(), any());
    }

    @Test
    void rotateAuthSessionRejectsMissingToken() {
        when(sessionRepository.findByTokenIdForUpdate(TOKEN_ID)).thenReturn(Optional.empty());

        assertThrows(
                InvalidRefreshTokenException.class,
                () -> customerService.rotateAuthSession(rotation(0L, Instant.now().plusSeconds(60)))
        );

        verifyNoInteractions(customerRepository);
        verify(sessionRepository, never()).saveAndFlush(any());
    }

    @Test
    void rotateAuthSessionRejectsMismatchedCustomerOrSession() {
        Instant expiresAt = Instant.now().plusSeconds(60);
        when(sessionRepository.findByTokenIdForUpdate(TOKEN_ID))
                .thenReturn(Optional.of(session(
                        TOKEN_ID, SESSION_ID, CUSTOMER_ID, 0, expiresAt, null
                )));

        assertThrows(
                InvalidRefreshTokenException.class,
                () -> customerService.rotateAuthSession(new RotateAuthSessionCommand(
                        CUSTOMER_ID, OTHER_ID, TOKEN_ID, NEW_TOKEN_ID, 0L, expiresAt
                ))
        );
        assertThrows(
                InvalidRefreshTokenException.class,
                () -> customerService.rotateAuthSession(new RotateAuthSessionCommand(
                        OTHER_ID, SESSION_ID, TOKEN_ID, NEW_TOKEN_ID, 0L, expiresAt
                ))
        );

        verifyNoInteractions(customerRepository);
        verify(sessionRepository, never()).revokeAllByCustomerId(any(), any());
        verify(sessionRepository, never()).revokeAllByCustomerIdAndSessionId(any(), any(), any());
        verify(sessionRepository, never()).saveAndFlush(any());
    }

    @Test
    void rotateAuthSessionReplayRevokesWholeSessionFamily() {
        CustomerRefreshSessionEntity oldSession = session(
                TOKEN_ID,
                SESSION_ID,
                CUSTOMER_ID,
                0,
                Instant.now().plusSeconds(60),
                Instant.now().minusSeconds(5)
        );
        when(sessionRepository.findByTokenIdForUpdate(TOKEN_ID))
                .thenReturn(Optional.of(oldSession));

        assertThrows(
                InvalidRefreshTokenException.class,
                () -> customerService.rotateAuthSession(rotation(0L, Instant.now().plusSeconds(60)))
        );

        verify(sessionRepository).revokeAllByCustomerIdAndSessionId(
                eq(CUSTOMER_ID), eq(SESSION_ID), any(Instant.class)
        );
        verifyNoInteractions(customerRepository);
        verify(sessionRepository, never()).saveAndFlush(any());
    }

    @Test
    void rotateAuthSessionRejectsExpiredToken() {
        when(sessionRepository.findByTokenIdForUpdate(TOKEN_ID))
                .thenReturn(Optional.of(session(
                        TOKEN_ID,
                        SESSION_ID,
                        CUSTOMER_ID,
                        0,
                        Instant.now().minusSeconds(1),
                        null
                )));

        assertThrows(
                InvalidRefreshTokenException.class,
                () -> customerService.rotateAuthSession(rotation(0L, Instant.now().plusSeconds(60)))
        );

        verifyNoInteractions(customerRepository);
        verify(sessionRepository, never()).revokeAllByCustomerId(any(), any());
        verify(sessionRepository, never()).revokeAllByCustomerIdAndSessionId(any(), any(), any());
        verify(sessionRepository, never()).saveAndFlush(any());
    }

    @Test
    void rotateAuthSessionRevokesAllCustomerSessionsOnVersionMismatch() {
        when(sessionRepository.findByTokenIdForUpdate(TOKEN_ID))
                .thenReturn(Optional.of(session(
                        TOKEN_ID,
                        SESSION_ID,
                        CUSTOMER_ID,
                        0,
                        Instant.now().plusSeconds(60),
                        null
                )));
        when(customerRepository.findById(CUSTOMER_ID))
                .thenReturn(Optional.of(customer("hash", 1)));

        assertThrows(
                InvalidRefreshTokenException.class,
                () -> customerService.rotateAuthSession(rotation(0L, Instant.now().plusSeconds(60)))
        );

        verify(sessionRepository).revokeAllByCustomerId(eq(CUSTOMER_ID), any(Instant.class));
        verify(sessionRepository, never()).saveAndFlush(any());
    }

    @Test
    void rotateAuthSessionRevokesAllCustomerSessionsWhenCustomerMissing() {
        when(sessionRepository.findByTokenIdForUpdate(TOKEN_ID))
                .thenReturn(Optional.of(session(
                        TOKEN_ID,
                        SESSION_ID,
                        CUSTOMER_ID,
                        0,
                        Instant.now().plusSeconds(60),
                        null
                )));
        when(customerRepository.findById(CUSTOMER_ID)).thenReturn(Optional.empty());

        assertThrows(
                InvalidRefreshTokenException.class,
                () -> customerService.rotateAuthSession(rotation(0L, Instant.now().plusSeconds(60)))
        );

        verify(sessionRepository).revokeAllByCustomerId(eq(CUSTOMER_ID), any(Instant.class));
        verify(sessionRepository, never()).saveAndFlush(any());
    }

    @Test
    void rotateAuthSessionValidatesNewExpiryBeforeLoadingToken() {
        assertThrows(
                InvalidCustomerException.class,
                () -> customerService.rotateAuthSession(
                        rotation(0L, Instant.now().minusSeconds(1))
                )
        );
        assertThrows(
                InvalidCustomerException.class,
                () -> customerService.rotateAuthSession(rotation(0L, null))
        );
        verifyNoInteractions(sessionRepository, customerRepository);
    }

    @Test
    void rotateAuthSessionDoesNotRollbackInvalidRefreshToken() throws Exception {
        Transactional transactional = CustomerService.class
                .getMethod("rotateAuthSession", RotateAuthSessionCommand.class)
                .getAnnotation(Transactional.class);

        assertTrue(transactional != null);
        assertTrue(Arrays.asList(transactional.noRollbackFor())
                .contains(InvalidRefreshTokenException.class));
    }

    @Test
    void revokeAuthSessionRevokesOnlyRequestedSession() {
        customerService.revokeAuthSession(new RevokeAuthSessionCommand(CUSTOMER_ID, SESSION_ID));

        verify(sessionRepository).revokeAllByCustomerIdAndSessionId(
                eq(CUSTOMER_ID), eq(SESSION_ID), any(Instant.class)
        );
    }

    @Test
    void revokeAuthSessionValidatesRequiredFields() {
        assertThrows(
                InvalidCustomerException.class,
                () -> customerService.revokeAuthSession(new RevokeAuthSessionCommand(null, SESSION_ID))
        );
        assertThrows(
                InvalidCustomerException.class,
                () -> customerService.revokeAuthSession(new RevokeAuthSessionCommand(CUSTOMER_ID, null))
        );
        verifyNoInteractions(sessionRepository);
    }

    @Test
    void authStateReturnsFalseForUnknownCustomerWithoutSessionQuery() {
        when(customerRepository.findById(CUSTOMER_ID)).thenReturn(Optional.empty());

        AuthStateResult result = customerService.authState(
                new AuthStateCommand(CUSTOMER_ID, SESSION_ID, 0L)
        );

        assertFalse(result.active());
        verifyNoInteractions(sessionRepository);
    }

    @Test
    void authStateReturnsFalseForVersionMismatchWithoutSessionQuery() {
        when(customerRepository.findById(CUSTOMER_ID))
                .thenReturn(Optional.of(customer("hash", 1)));

        AuthStateResult result = customerService.authState(
                new AuthStateCommand(CUSTOMER_ID, SESSION_ID, 0L)
        );

        assertFalse(result.active());
        verifyNoInteractions(sessionRepository);
    }

    @Test
    void authStateReturnsFalseForMissingFields() {
        assertFalse(customerService.authState(new AuthStateCommand(null, SESSION_ID, 0L)).active());
        assertFalse(customerService.authState(new AuthStateCommand(CUSTOMER_ID, null, 0L)).active());
        assertFalse(customerService.authState(new AuthStateCommand(CUSTOMER_ID, SESSION_ID, null)).active());
        verifyNoInteractions(customerRepository, sessionRepository);
    }

    @Test
    void authStateReflectsRepositoryLookup() {
        when(customerRepository.findById(CUSTOMER_ID))
                .thenReturn(Optional.of(customer("hash", 0)));
        when(sessionRepository
                .existsByCustomerIdAndSessionIdAndAuthVersionAndRevokedAtIsNullAndExpiresAtAfter(
                        eq(CUSTOMER_ID), eq(SESSION_ID), eq(0L), any(Instant.class)
                ))
                .thenReturn(true, false);

        assertTrue(customerService.authState(
                new AuthStateCommand(CUSTOMER_ID, SESSION_ID, 0L)
        ).active());
        assertFalse(customerService.authState(
                new AuthStateCommand(CUSTOMER_ID, SESSION_ID, 0L)
        ).active());
    }

    private RotateAuthSessionCommand rotation(Long authVersion, Instant newExpiresAt) {
        return new RotateAuthSessionCommand(
                CUSTOMER_ID,
                SESSION_ID,
                TOKEN_ID,
                NEW_TOKEN_ID,
                authVersion,
                newExpiresAt
        );
    }

    private CustomerEntity customer(String passwordHash, long authVersion) {
        CustomerEntity customer = new CustomerEntity(
                CUSTOMER_ID,
                "demo@example.com",
                "Demo",
                passwordHash,
                CREATED_AT
        );
        for (long index = 0; index < authVersion; index++) {
            customer.changePassword(passwordHash, CREATED_AT.plusSeconds(index + 1));
        }
        return customer;
    }

    private CustomerRefreshSessionEntity session(
            UUID tokenId,
            UUID sessionId,
            UUID customerId,
            long authVersion,
            Instant expiresAt,
            Instant revokedAt
    ) {
        CustomerRefreshSessionEntity session = new CustomerRefreshSessionEntity(
                tokenId,
                sessionId,
                customerId,
                authVersion,
                expiresAt,
                CREATED_AT
        );
        if (revokedAt != null) {
            session.revoke(revokedAt);
        }
        return session;
    }
}
