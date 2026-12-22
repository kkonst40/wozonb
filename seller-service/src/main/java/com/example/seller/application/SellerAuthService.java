package com.example.seller.application;

import com.example.seller.domain.SellerEntity;
import com.example.seller.domain.SellerRefreshSessionEntity;
import com.example.seller.repository.SellerRefreshSessionRepository;
import com.example.seller.repository.SellerRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Service
public class SellerAuthService {

    private final SellerRepository sellerRepository;
    private final SellerRefreshSessionRepository sessionRepository;
    private final PasswordEncoder passwordEncoder;
    private final String dummyPasswordHash;

    public SellerAuthService(
            SellerRepository sellerRepository,
            SellerRefreshSessionRepository sessionRepository,
            PasswordEncoder passwordEncoder
    ) {
        this.sellerRepository = sellerRepository;
        this.sessionRepository = sessionRepository;
        this.passwordEncoder = passwordEncoder;
        this.dummyPasswordHash = passwordEncoder.encode("dummy-password-for-timing");
    }

    @Transactional(readOnly = true)
    public SellerAuthResult authenticate(AuthenticateSellerCommand command) {
        String email = SellerValidation.normalizeEmail(command.email());
        String rawPassword = command.password();
        boolean candidate = SellerValidation.isBcryptCandidate(rawPassword);
        SellerEntity seller = sellerRepository.findByEmail(email).orElse(null);
        if (seller == null) {
            runDummyCheck(candidate ? rawPassword : "");
            throw new InvalidCredentialsException();
        }
        if (!candidate) {
            runDummyCheck("");
            throw new InvalidCredentialsException();
        }
        if (!passwordEncoder.matches(rawPassword, seller.getPasswordHash())) {
            throw new InvalidCredentialsException();
        }
        return toAuthResult(seller);
    }

    @Transactional
    public void changePassword(UUID sellerId, ChangePasswordCommand command) {
        SellerEntity seller = sellerRepository.findById(sellerId)
                .orElseThrow(() -> new SellerNotFoundException(sellerId));
        if (!matchesPassword(command.currentPassword(), seller.getPasswordHash())) {
            throw new InvalidCurrentPasswordException();
        }
        SellerValidation.validateNewPassword(command.newPassword());
        Instant now = Instant.now();
        seller.changePassword(passwordEncoder.encode(command.newPassword()), now);
        sellerRepository.saveAndFlush(seller);
        sessionRepository.revokeAllBySellerId(sellerId, now);
    }

    @Transactional
    public void createAuthSession(CreateAuthSessionCommand command) {
        SellerEntity seller = sellerRepository.findById(command.sellerId())
                .orElseThrow(() -> new SellerNotFoundException(command.sellerId()));
        if (seller.getAuthVersion() != command.authVersion()) {
            throw new InvalidCredentialsException();
        }
        Instant now = Instant.now();
        if (!command.expiresAt().isAfter(now)) {
            throw new InvalidSellerException("expiresAt must be in the future");
        }
        SellerRefreshSessionEntity session = new SellerRefreshSessionEntity(
                command.tokenId(),
                command.sessionId(),
                command.sellerId(),
                command.authVersion(),
                command.expiresAt(),
                now
        );
        try {
            sessionRepository.saveAndFlush(session);
        } catch (DataIntegrityViolationException exception) {
            throw new InvalidSellerException("Auth session already exists");
        }
    }

    @Transactional(noRollbackFor = InvalidRefreshTokenException.class)
    public SellerAuthResult rotateAuthSession(RotateAuthSessionCommand command) {
        Instant now = Instant.now();
        if (!command.newExpiresAt().isAfter(now)) {
            throw new InvalidSellerException("newExpiresAt must be in the future");
        }
        if (command.oldTokenId().equals(command.newTokenId())) {
            throw new InvalidSellerException("newTokenId must differ from oldTokenId");
        }

        SellerRefreshSessionEntity oldSession = sessionRepository
                .findByTokenIdForUpdate(command.oldTokenId())
                .orElseThrow(InvalidRefreshTokenException::new);
        if (!oldSession.getSellerId().equals(command.sellerId())
                || !oldSession.getSessionId().equals(command.sessionId())) {
            throw new InvalidRefreshTokenException();
        }
        if (oldSession.getRevokedAt() != null) {
            sessionRepository.revokeAllBySellerIdAndSessionId(
                    oldSession.getSellerId(),
                    oldSession.getSessionId(),
                    now
            );
            throw new InvalidRefreshTokenException();
        }
        if (!oldSession.getExpiresAt().isAfter(now)) {
            throw new InvalidRefreshTokenException();
        }
        SellerEntity seller = sellerRepository.findById(oldSession.getSellerId()).orElse(null);
        if (seller == null
                || seller.getAuthVersion() != oldSession.getAuthVersion()
                || seller.getAuthVersion() != command.authVersion()) {
            sessionRepository.revokeAllBySellerId(oldSession.getSellerId(), now);
            throw new InvalidRefreshTokenException();
        }

        oldSession.revoke(now);
        sessionRepository.save(oldSession);
        SellerRefreshSessionEntity replacement = new SellerRefreshSessionEntity(
                command.newTokenId(),
                oldSession.getSessionId(),
                oldSession.getSellerId(),
                seller.getAuthVersion(),
                command.newExpiresAt(),
                now
        );
        try {
            sessionRepository.saveAndFlush(replacement);
        } catch (DataIntegrityViolationException exception) {
            throw new InvalidSellerException("Auth session already exists");
        }
        return toAuthResult(seller);
    }

    @Transactional
    public void revokeAuthSession(RevokeAuthSessionCommand command) {
        sessionRepository.revokeAllBySellerIdAndSessionId(
                command.sellerId(),
                command.sessionId(),
                Instant.now()
        );
    }

    @Transactional(readOnly = true)
    public boolean isAuthStateActive(AuthStateCommand command) {
        SellerEntity seller = sellerRepository.findById(command.sellerId()).orElse(null);
        if (seller == null || seller.getAuthVersion() != command.authVersion()) {
            return false;
        }
        return sessionRepository
                .existsBySellerIdAndSessionIdAndAuthVersionAndRevokedAtIsNullAndExpiresAtAfter(
                        command.sellerId(),
                        command.sessionId(),
                        command.authVersion(),
                        Instant.now()
                );
    }

    private boolean matchesPassword(String rawPassword, String passwordHash) {
        if (!SellerValidation.isBcryptCandidate(rawPassword)) {
            return false;
        }
        return passwordEncoder.matches(rawPassword, passwordHash);
    }

    private void runDummyCheck(String rawPassword) {
        passwordEncoder.matches(rawPassword, dummyPasswordHash);
    }

    private SellerAuthResult toAuthResult(SellerEntity seller) {
        return new SellerAuthResult(
                seller.getSellerId(),
                seller.getName(),
                seller.getEmail(),
                seller.getCreatedAt(),
                seller.getUpdatedAt(),
                seller.getAuthVersion()
        );
    }
}
