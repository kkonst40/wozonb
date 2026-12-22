package com.example.seller.api;

import com.example.seller.api.dto.AuthStateRequest;
import com.example.seller.api.dto.AuthenticateSellerRequest;
import com.example.seller.api.dto.ChangePasswordRequest;
import com.example.seller.api.dto.CreateAuthSessionRequest;
import com.example.seller.api.dto.CreateSellerRequest;
import com.example.seller.api.dto.RevokeAuthSessionRequest;
import com.example.seller.api.dto.RotateAuthSessionRequest;
import com.example.seller.api.dto.SellerAuthResponse;
import com.example.seller.api.dto.SellerPageResponse;
import com.example.seller.api.dto.SellerResponse;
import com.example.seller.api.dto.UpdateSellerRequest;
import com.example.seller.application.AuthStateCommand;
import com.example.seller.application.AuthenticateSellerCommand;
import com.example.seller.application.ChangePasswordCommand;
import com.example.seller.application.CreateAuthSessionCommand;
import com.example.seller.application.CreateSellerCommand;
import com.example.seller.application.RevokeAuthSessionCommand;
import com.example.seller.application.RotateAuthSessionCommand;
import com.example.seller.application.SellerAuthResult;
import com.example.seller.application.SellerPageResult;
import com.example.seller.application.SellerResult;
import com.example.seller.application.UpdateSellerCommand;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class SellerMapper {

    public CreateSellerCommand toCommand(CreateSellerRequest request) {
        return new CreateSellerCommand(request.name(), request.email(), request.password());
    }

    public UpdateSellerCommand toCommand(UpdateSellerRequest request) {
        return new UpdateSellerCommand(request.name(), request.email());
    }

    public AuthenticateSellerCommand toCommand(AuthenticateSellerRequest request) {
        return new AuthenticateSellerCommand(request.email(), request.password());
    }

    public ChangePasswordCommand toCommand(ChangePasswordRequest request) {
        return new ChangePasswordCommand(request.currentPassword(), request.newPassword());
    }

    public CreateAuthSessionCommand toCommand(CreateAuthSessionRequest request) {
        return new CreateAuthSessionCommand(
                request.sellerId(),
                request.sessionId(),
                request.tokenId(),
                request.authVersion(),
                request.expiresAt()
        );
    }

    public RotateAuthSessionCommand toCommand(RotateAuthSessionRequest request) {
        return new RotateAuthSessionCommand(
                request.sellerId(),
                request.sessionId(),
                request.oldTokenId(),
                request.newTokenId(),
                request.authVersion(),
                request.newExpiresAt()
        );
    }

    public RevokeAuthSessionCommand toCommand(RevokeAuthSessionRequest request) {
        return new RevokeAuthSessionCommand(request.sellerId(), request.sessionId());
    }

    public AuthStateCommand toCommand(AuthStateRequest request) {
        return new AuthStateCommand(
                request.sellerId(),
                request.sessionId(),
                request.authVersion()
        );
    }

    public SellerResponse toResponse(SellerResult result) {
        return new SellerResponse(
                result.sellerId(),
                result.name(),
                result.email(),
                result.createdAt(),
                result.updatedAt()
        );
    }

    public SellerAuthResponse toAuthResponse(SellerAuthResult result) {
        return new SellerAuthResponse(
                result.sellerId(),
                result.name(),
                result.email(),
                result.createdAt(),
                result.updatedAt(),
                result.authVersion()
        );
    }

    public SellerPageResponse toResponse(SellerPageResult result) {
        List<SellerResponse> items = result.items().stream()
                .map(this::toResponse)
                .toList();
        return new SellerPageResponse(
                items,
                result.page(),
                result.size(),
                result.totalElements(),
                result.totalPages()
        );
    }
}
