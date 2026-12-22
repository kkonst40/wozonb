package com.example.customer.application;

import com.example.customer.domain.CustomerEntity;
import com.example.customer.domain.CustomerRefreshSessionEntity;
import com.example.customer.repository.CustomerRefreshSessionRepository;
import com.example.customer.repository.CustomerRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class CustomerService {

    private static final int MAX_EMAIL_LENGTH = 320;
    private static final int MAX_EMAIL_LOCAL_LENGTH = 64;
    private static final int MAX_EMAIL_DOMAIN_LENGTH = 255;
    private static final int MAX_NAME_LENGTH = 200;
    private static final int MIN_PASSWORD_LENGTH = 6;
    private static final int MAX_PASSWORD_BYTES = 72;
    private static final String DUMMY_PASSWORD_HASH =
            "$2y$12$a.qAkZoKHobS7EQLNLVUjO2uALdm/GdUsy42krsG7hwXV9rV3UU/i";
    private static final Pattern EMAIL_PATTERN = Pattern.compile(
            "^[a-z0-9!#$%&'*+/=?^_`{|}~-]+(?:\\.[a-z0-9!#$%&'*+/=?^_`{|}~-]+)*@"
                    + "(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z]{2,63}$"
    );

    private final CustomerRepository customerRepository;
    private final CustomerRefreshSessionRepository sessionRepository;
    private final PasswordEncoder passwordEncoder;
    private final CustomerMetrics metrics;

    public CustomerService(
            CustomerRepository customerRepository,
            CustomerRefreshSessionRepository sessionRepository,
            PasswordEncoder passwordEncoder,
            CustomerMetrics metrics
    ) {
        this.customerRepository = customerRepository;
        this.sessionRepository = sessionRepository;
        this.passwordEncoder = passwordEncoder;
        this.metrics = metrics;
    }

    @Transactional(readOnly = true)
    public CustomerResult get(UUID customerId) {
        CustomerEntity customer = customerRepository.findById(customerId).orElse(null);
        if (customer == null) {
            metrics.lookupNotFound();
            throw new CustomerNotFoundException(customerId);
        }
        metrics.lookupFound();
        return toResult(customer);
    }

    @Transactional(readOnly = true)
    public CustomerResult getByEmail(String rawEmail) {
        String email = normalizeEmail(rawEmail);
        CustomerEntity customer = customerRepository.findByEmail(email).orElse(null);
        if (customer == null) {
            metrics.lookupNotFound();
            throw new CustomerNotFoundException("Customer not found for email: " + email);
        }
        metrics.lookupFound();
        return toResult(customer);
    }

    @Transactional(readOnly = true)
    public CustomerPageResult list(Pageable pageable) {
        Page<CustomerEntity> page = customerRepository.findAll(pageable);
        return new CustomerPageResult(
                page.getContent().stream()
                        .map(this::toResult)
                        .toList(),
                page.getNumber(),
                page.getSize(),
                page.getTotalElements(),
                page.getTotalPages()
        );
    }

    @Transactional
    public CustomerResult create(CreateCustomerCommand command) {
        String email = normalizeEmail(command.email());
        String name = normalizeName(command.name());
        String password = validateNewPassword(command.password());
        if (customerRepository.existsByEmail(email)) {
            throw new DuplicateEmailException(email);
        }

        Instant now = Instant.now();
        CustomerEntity customer = new CustomerEntity(
                UUID.randomUUID(),
                email,
                name,
                passwordEncoder.encode(password),
                now
        );
        try {
            customerRepository.saveAndFlush(customer);
        } catch (DataIntegrityViolationException exception) {
            throw new DuplicateEmailException(email);
        }
        metrics.created();
        return toResult(customer);
    }

    @Transactional
    public CustomerResult update(UUID customerId, UpdateCustomerCommand command) {
        CustomerEntity customer = customerRepository.findById(customerId)
                .orElseThrow(() -> new CustomerNotFoundException(customerId));
        String email = normalizeEmail(command.email());
        String name = normalizeName(command.name());
        if (!customer.getEmail().equals(email) && customerRepository.existsByEmail(email)) {
            throw new DuplicateEmailException(email);
        }

        customer.update(email, name, Instant.now());
        try {
            customerRepository.saveAndFlush(customer);
        } catch (DataIntegrityViolationException exception) {
            throw new DuplicateEmailException(email);
        }
        metrics.updated();
        return toResult(customer);
    }

    @Transactional(readOnly = true)
    public CustomerAuthResult authenticate(AuthenticateCustomerCommand command) {
        String email = normalizeEmail(command.email());
        String password = command.password() == null ? "" : command.password();
        CustomerEntity customer = customerRepository.findByEmail(email).orElse(null);
        if (customer == null) {
            passwordMatches(password, DUMMY_PASSWORD_HASH);
            throw new InvalidCredentialsException();
        }
        if (!passwordMatches(password, customer.getPasswordHash())) {
            throw new InvalidCredentialsException();
        }
        return toAuthResult(customer);
    }

    @Transactional
    public void changePassword(UUID customerId, ChangePasswordCommand command) {
        CustomerEntity customer = customerRepository.findById(customerId)
                .orElseThrow(() -> new CustomerNotFoundException(customerId));
        String currentPassword = command.currentPassword() == null
                ? ""
                : command.currentPassword();
        if (!passwordMatches(currentPassword, customer.getPasswordHash())) {
            throw new InvalidCurrentPasswordException();
        }
        String newPassword = validateNewPassword(command.newPassword());
        Instant now = Instant.now();
        customer.changePassword(passwordEncoder.encode(newPassword), now);
        customerRepository.saveAndFlush(customer);
        sessionRepository.revokeAllByCustomerId(customerId, now);
    }

    @Transactional
    public void createAuthSession(CreateAuthSessionCommand command) {
        requireField(command.customerId(), "customerId");
        requireField(command.sessionId(), "sessionId");
        requireField(command.tokenId(), "tokenId");
        Long authVersion = requireField(command.authVersion(), "authVersion");

        CustomerEntity customer = customerRepository.findById(command.customerId())
                .orElseThrow(() -> new CustomerNotFoundException(command.customerId()));
        if (customer.getAuthVersion() != authVersion) {
            throw new InvalidCredentialsException();
        }
        Instant now = Instant.now();
        requireFutureExpiry(command.expiresAt(), "expiresAt", now);

        CustomerRefreshSessionEntity session = new CustomerRefreshSessionEntity(
                command.tokenId(),
                command.sessionId(),
                command.customerId(),
                authVersion,
                command.expiresAt(),
                now
        );
        sessionRepository.saveAndFlush(session);
    }

    @Transactional(noRollbackFor = InvalidRefreshTokenException.class)
    public CustomerAuthResult rotateAuthSession(RotateAuthSessionCommand command) {
        requireField(command.customerId(), "customerId");
        requireField(command.sessionId(), "sessionId");
        requireField(command.oldTokenId(), "oldTokenId");
        requireField(command.newTokenId(), "newTokenId");
        Long authVersion = requireField(command.authVersion(), "authVersion");
        Instant now = Instant.now();
        requireFutureExpiry(command.newExpiresAt(), "newExpiresAt", now);

        CustomerRefreshSessionEntity oldSession = sessionRepository
                .findByTokenIdForUpdate(command.oldTokenId())
                .orElseThrow(InvalidRefreshTokenException::new);
        if (!oldSession.getCustomerId().equals(command.customerId())
                || !oldSession.getSessionId().equals(command.sessionId())) {
            throw new InvalidRefreshTokenException();
        }
        if (oldSession.getRevokedAt() != null) {
            sessionRepository.revokeAllByCustomerIdAndSessionId(
                    oldSession.getCustomerId(),
                    oldSession.getSessionId(),
                    now
            );
            throw new InvalidRefreshTokenException();
        }
        if (!oldSession.getExpiresAt().isAfter(now)) {
            throw new InvalidRefreshTokenException();
        }
        CustomerEntity customer = customerRepository.findById(command.customerId()).orElse(null);
        if (customer == null
                || customer.getAuthVersion() != oldSession.getAuthVersion()
                || authVersion != oldSession.getAuthVersion()) {
            sessionRepository.revokeAllByCustomerId(command.customerId(), now);
            throw new InvalidRefreshTokenException();
        }

        oldSession.revoke(now);
        sessionRepository.saveAndFlush(oldSession);
        CustomerRefreshSessionEntity newSession = new CustomerRefreshSessionEntity(
                command.newTokenId(),
                oldSession.getSessionId(),
                oldSession.getCustomerId(),
                oldSession.getAuthVersion(),
                command.newExpiresAt(),
                now
        );
        sessionRepository.saveAndFlush(newSession);
        return toAuthResult(customer);
    }

    @Transactional
    public void revokeAuthSession(RevokeAuthSessionCommand command) {
        requireField(command.customerId(), "customerId");
        requireField(command.sessionId(), "sessionId");
        sessionRepository.revokeAllByCustomerIdAndSessionId(
                command.customerId(),
                command.sessionId(),
                Instant.now()
        );
    }

    @Transactional(readOnly = true)
    public AuthStateResult authState(AuthStateCommand command) {
        if (command.customerId() == null
                || command.sessionId() == null
                || command.authVersion() == null) {
            return new AuthStateResult(false);
        }
        CustomerEntity customer = customerRepository.findById(command.customerId()).orElse(null);
        if (customer == null || customer.getAuthVersion() != command.authVersion()) {
            return new AuthStateResult(false);
        }
        boolean active = sessionRepository
                .existsByCustomerIdAndSessionIdAndAuthVersionAndRevokedAtIsNullAndExpiresAtAfter(
                        command.customerId(),
                        command.sessionId(),
                        command.authVersion(),
                        Instant.now()
                );
        return new AuthStateResult(active);
    }

    private CustomerResult toResult(CustomerEntity customer) {
        return new CustomerResult(
                customer.getCustomerId(),
                customer.getEmail(),
                customer.getName(),
                customer.getCreatedAt(),
                customer.getUpdatedAt()
        );
    }

    private CustomerAuthResult toAuthResult(CustomerEntity customer) {
        return new CustomerAuthResult(
                customer.getCustomerId(),
                customer.getEmail(),
                customer.getName(),
                customer.getCreatedAt(),
                customer.getUpdatedAt(),
                customer.getAuthVersion()
        );
    }

    private boolean passwordMatches(String rawPassword, String passwordHash) {
        if (rawPassword.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
            return false;
        }
        try {
            return passwordEncoder.matches(rawPassword, passwordHash);
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    private String validateNewPassword(String password) {
        if (password == null || password.isBlank()) {
            throw new InvalidCustomerException("password is required");
        }
        if (password.length() < MIN_PASSWORD_LENGTH) {
            throw new InvalidCustomerException(
                    "password must be at least " + MIN_PASSWORD_LENGTH + " characters"
            );
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
            throw new InvalidCustomerException(
                    "password must not exceed " + MAX_PASSWORD_BYTES + " bytes"
            );
        }
        return password;
    }

    private void requireFutureExpiry(Instant expiresAt, String field, Instant now) {
        if (expiresAt == null) {
            throw new InvalidCustomerException(field + " is required");
        }
        if (!expiresAt.isAfter(now)) {
            throw new InvalidCustomerException(field + " must be in the future");
        }
    }

    private <T> T requireField(T value, String field) {
        if (value == null) {
            throw new InvalidCustomerException(field + " is required");
        }
        return value;
    }

    private String normalizeEmail(String email) {
        if (email == null) {
            throw new InvalidCustomerException("email is required");
        }
        String normalized = email.trim().toLowerCase(Locale.ROOT);
        if (normalized.isEmpty()) {
            throw new InvalidCustomerException("email is required");
        }
        if (normalized.length() > MAX_EMAIL_LENGTH) {
            throw new InvalidCustomerException("email must not exceed " + MAX_EMAIL_LENGTH + " characters");
        }
        int atIndex = normalized.indexOf('@');
        if (atIndex > MAX_EMAIL_LOCAL_LENGTH) {
            throw new InvalidCustomerException(
                    "email local part must not exceed " + MAX_EMAIL_LOCAL_LENGTH + " characters"
            );
        }
        if (atIndex >= 0 && normalized.length() - atIndex - 1 > MAX_EMAIL_DOMAIN_LENGTH) {
            throw new InvalidCustomerException(
                    "email domain must not exceed " + MAX_EMAIL_DOMAIN_LENGTH + " characters"
            );
        }
        if (!EMAIL_PATTERN.matcher(normalized).matches()) {
            throw new InvalidCustomerException("email must be a valid email address");
        }
        return normalized;
    }

    private String normalizeName(String name) {
        if (name == null) {
            return null;
        }
        String normalized = name.trim();
        if (normalized.isEmpty()) {
            return null;
        }
        if (normalized.length() > MAX_NAME_LENGTH) {
            throw new InvalidCustomerException("name must not exceed " + MAX_NAME_LENGTH + " characters");
        }
        return normalized;
    }
}
