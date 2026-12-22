package com.example.bff.application;

import com.example.bff.config.BffProperties;
import com.example.bff.security.JwtTokenService;
import com.example.bff.upstream.CustomerClient;
import com.example.bff.upstream.SellerClient;
import com.example.bff.upstream.UpstreamFailureException;
import com.example.bff.upstream.UpstreamHttpException;
import com.example.bff.upstream.dto.CustomerAuthDto;
import com.example.bff.upstream.dto.CustomerDto;
import com.example.bff.upstream.dto.SellerAuthDto;
import com.example.bff.upstream.dto.SellerDto;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.UUID;

@Service
public class AuthService {

    private final CustomerClient customerClient;
    private final SellerClient sellerClient;
    private final JwtTokenService jwtTokenService;
    private final BffProperties properties;

    public AuthService(
            CustomerClient customerClient,
            SellerClient sellerClient,
            JwtTokenService jwtTokenService,
            BffProperties properties
    ) {
        this.customerClient = customerClient;
        this.sellerClient = sellerClient;
        this.jwtTokenService = jwtTokenService;
        this.properties = properties;
    }

    public AuthSession<CustomerDto> register(String email, String name, String password) {
        customerClient.create(new CustomerRegistration(email, name, password));
        CustomerAuthDto authenticated = customerClient.authenticate(email, password);
        return issueCustomerSession(authenticated);
    }

    public AuthSession<CustomerDto> login(String email, String password) {
        CustomerAuthDto authenticated = customerClient.authenticate(email, password);
        return issueCustomerSession(authenticated);
    }

    public AuthSession<CustomerDto> refreshCustomer(String refreshToken) {
        JwtTokenService.RefreshClaims claims = jwtTokenService.parseRefreshToken(refreshToken);
        if (!"customer".equals(claims.role())) {
            throw new BffUnauthorizedException("Refresh token is invalid or expired");
        }
        Instant now = Instant.now();
        UUID newTokenId = UUID.randomUUID();
        Instant newExpiresAt = jwtTokenService.refreshExpiresAt(now);
        CustomerAuthDto authenticated;
        try {
            authenticated = customerClient.rotateAuthSession(
                    claims.subjectId(),
                    claims.sessionId(),
                    claims.tokenId(),
                    newTokenId,
                    claims.authVersion(),
                    newExpiresAt
            );
        } catch (UpstreamHttpException exception) {
            if (exception.status() == 401) {
                throw new BffUnauthorizedException("Refresh token is invalid or expired");
            }
            throw exception;
        }
        return issueRotatedCustomerSession(
                authenticated,
                claims.sessionId(),
                newTokenId,
                now
        );
    }

    public void logoutCustomer(String refreshToken) {
        try {
            JwtTokenService.RefreshClaims claims = jwtTokenService.parseRefreshToken(refreshToken);
            if ("customer".equals(claims.role())) {
                customerClient.revokeAuthSession(claims.subjectId(), claims.sessionId());
            }
        } catch (BffUnauthorizedException | UpstreamHttpException | UpstreamFailureException ignored) {
            // Logout always clears the client cookie; upstream failures fail closed on later requests.
        }
    }

    public void changeCustomerPassword(UUID customerId, String currentPassword, String newPassword) {
        customerClient.changePassword(customerId, currentPassword, newPassword);
    }

    public AuthSession<SellerDto> loginSeller(String email, String password) {
        SellerAuthDto authenticated = sellerClient.authenticate(email, password);
        return issueSellerSession(authenticated);
    }

    public AuthSession<SellerDto> refreshSeller(String refreshToken) {
        JwtTokenService.RefreshClaims claims = jwtTokenService.parseRefreshToken(refreshToken);
        if (!"seller".equals(claims.role())) {
            throw new BffUnauthorizedException("Refresh token is invalid or expired");
        }
        Instant now = Instant.now();
        UUID newTokenId = UUID.randomUUID();
        Instant newExpiresAt = jwtTokenService.refreshExpiresAt(now);
        SellerAuthDto authenticated;
        try {
            authenticated = sellerClient.rotateAuthSession(
                    claims.subjectId(),
                    claims.sessionId(),
                    claims.tokenId(),
                    newTokenId,
                    claims.authVersion(),
                    newExpiresAt
            );
        } catch (UpstreamHttpException exception) {
            if (exception.status() == 401) {
                throw new BffUnauthorizedException("Refresh token is invalid or expired");
            }
            throw exception;
        }
        return issueRotatedSellerSession(authenticated, claims.sessionId(), newTokenId, now);
    }

    public void logoutSeller(String refreshToken) {
        try {
            JwtTokenService.RefreshClaims claims = jwtTokenService.parseRefreshToken(refreshToken);
            if ("seller".equals(claims.role())) {
                sellerClient.revokeAuthSession(claims.subjectId(), claims.sessionId());
            }
        } catch (BffUnauthorizedException | UpstreamHttpException | UpstreamFailureException ignored) {
            // Logout always clears the client cookie; upstream failures fail closed on later requests.
        }
    }

    public void changeSellerPassword(UUID sellerId, String currentPassword, String newPassword) {
        sellerClient.changePassword(sellerId, currentPassword, newPassword);
    }

    public void loginAdmin(String token) {
        String expected = properties.adminToken();
        if (token == null || expected == null || expected.isBlank()
                || !MessageDigest.isEqual(
                        token.getBytes(StandardCharsets.UTF_8),
                        expected.getBytes(StandardCharsets.UTF_8)
                )) {
            throw new BffUnauthorizedException("Invalid admin token");
        }
    }

    private AuthSession<CustomerDto> issueCustomerSession(CustomerAuthDto authenticated) {
        Instant now = Instant.now();
        UUID sessionId = UUID.randomUUID();
        UUID tokenId = UUID.randomUUID();
        customerClient.createAuthSession(
                authenticated.customerId(),
                sessionId,
                tokenId,
                authenticated.authVersion(),
                jwtTokenService.refreshExpiresAt(now)
        );
        JwtTokenService.TokenPair tokens = jwtTokenService.issue(
                authenticated.customerId(),
                "customer",
                sessionId,
                tokenId,
                authenticated.authVersion(),
                now
        );
        return new AuthSession<>(
                customerProfile(authenticated),
                tokens.accessToken(),
                tokens.expiresIn(),
                tokens.refreshToken()
        );
    }

    private AuthSession<CustomerDto> issueRotatedCustomerSession(
            CustomerAuthDto authenticated,
            UUID sessionId,
            UUID newTokenId,
            Instant now
    ) {
        JwtTokenService.TokenPair tokens = jwtTokenService.issue(
                authenticated.customerId(),
                "customer",
                sessionId,
                newTokenId,
                authenticated.authVersion(),
                now
        );
        return new AuthSession<>(
                customerProfile(authenticated),
                tokens.accessToken(),
                tokens.expiresIn(),
                tokens.refreshToken()
        );
    }

    private AuthSession<SellerDto> issueSellerSession(SellerAuthDto authenticated) {
        Instant now = Instant.now();
        UUID sessionId = UUID.randomUUID();
        UUID tokenId = UUID.randomUUID();
        sellerClient.createAuthSession(
                authenticated.sellerId(),
                sessionId,
                tokenId,
                authenticated.authVersion(),
                jwtTokenService.refreshExpiresAt(now)
        );
        JwtTokenService.TokenPair tokens = jwtTokenService.issue(
                authenticated.sellerId(),
                "seller",
                sessionId,
                tokenId,
                authenticated.authVersion(),
                now
        );
        return new AuthSession<>(
                sellerProfile(authenticated),
                tokens.accessToken(),
                tokens.expiresIn(),
                tokens.refreshToken()
        );
    }

    private AuthSession<SellerDto> issueRotatedSellerSession(
            SellerAuthDto authenticated,
            UUID sessionId,
            UUID newTokenId,
            Instant now
    ) {
        JwtTokenService.TokenPair tokens = jwtTokenService.issue(
                authenticated.sellerId(),
                "seller",
                sessionId,
                newTokenId,
                authenticated.authVersion(),
                now
        );
        return new AuthSession<>(
                sellerProfile(authenticated),
                tokens.accessToken(),
                tokens.expiresIn(),
                tokens.refreshToken()
        );
    }

    private CustomerDto customerProfile(CustomerAuthDto authenticated) {
        return new CustomerDto(
                authenticated.customerId(),
                authenticated.email(),
                authenticated.name(),
                authenticated.createdAt(),
                authenticated.updatedAt()
        );
    }

    private SellerDto sellerProfile(SellerAuthDto authenticated) {
        return new SellerDto(
                authenticated.sellerId(),
                authenticated.name(),
                authenticated.email(),
                authenticated.createdAt(),
                authenticated.updatedAt()
        );
    }

    public record AuthSession<T>(T profile, String accessToken, long expiresIn, String refreshToken) {
    }

    private record CustomerRegistration(String email, String name, String password) {
    }
}
