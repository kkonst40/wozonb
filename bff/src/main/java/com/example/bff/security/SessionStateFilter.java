package com.example.bff.security;

import com.example.bff.upstream.CustomerClient;
import com.example.bff.upstream.SellerClient;
import com.example.bff.upstream.UpstreamFailureException;
import com.example.bff.upstream.UpstreamHttpException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

@Component
public class SessionStateFilter extends OncePerRequestFilter {

    private final CustomerClient customerClient;
    private final SellerClient sellerClient;
    private final SecurityErrorHandler errorHandler;

    public SessionStateFilter(
            CustomerClient customerClient,
            SellerClient sellerClient,
            SecurityErrorHandler errorHandler
    ) {
        this.customerClient = customerClient;
        this.sellerClient = sellerClient;
        this.errorHandler = errorHandler;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (!(authentication instanceof JwtAuthenticationToken jwtAuthentication)) {
            filterChain.doFilter(request, response);
            return;
        }
        Jwt jwt = jwtAuthentication.getToken();
        try {
            UUID subjectId = UUID.fromString(jwt.getSubject());
            UUID sessionId = UUID.fromString(jwt.getClaimAsString("sid"));
            Number version = jwt.getClaim("ver");
            String role = jwt.getClaimAsString("role");
            if (version == null || role == null) {
                reject(response);
                return;
            }
            long authVersion = version.longValue();
            boolean active = switch (role) {
                case "customer" -> customerClient.isAuthStateActive(subjectId, sessionId, authVersion);
                case "seller" -> sellerClient.isAuthStateActive(subjectId, sessionId, authVersion);
                default -> false;
            };
            if (!active) {
                reject(response);
                return;
            }
        } catch (UpstreamFailureException exception) {
            SecurityContextHolder.clearContext();
            writeUpstreamFailure(response, exception);
            return;
        } catch (UpstreamHttpException exception) {
            SecurityContextHolder.clearContext();
            errorHandler.writeProblem(
                    response,
                    exception.status(),
                    exception.code(),
                    exception.getMessage()
            );
            return;
        } catch (RuntimeException exception) {
            reject(response);
            return;
        }
        filterChain.doFilter(request, response);
    }

    private void reject(HttpServletResponse response) throws IOException {
        SecurityContextHolder.clearContext();
        errorHandler.writeProblem(
                response,
                HttpServletResponse.SC_UNAUTHORIZED,
                "unauthorized",
                "Session is invalid or expired"
        );
    }

    private void writeUpstreamFailure(
            HttpServletResponse response,
            UpstreamFailureException exception
    ) throws IOException {
        switch (exception.kind()) {
            case UNAVAILABLE -> errorHandler.writeProblem(
                    response,
                    503,
                    "upstream_unavailable",
                    exception.getMessage()
            );
            case TIMEOUT -> errorHandler.writeProblem(
                    response,
                    504,
                    "upstream_timeout",
                    exception.getMessage()
            );
            case UPSTREAM_ERROR, INVALID_RESPONSE -> errorHandler.writeProblem(
                    response,
                    502,
                    "upstream_error",
                    exception.getMessage()
            );
        }
    }
}
