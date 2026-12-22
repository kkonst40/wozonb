package com.example.customer.api;

import com.example.customer.api.dto.AuthStateRequest;
import com.example.customer.api.dto.AuthStateResponse;
import com.example.customer.api.dto.AuthenticateCustomerRequest;
import com.example.customer.api.dto.ChangePasswordRequest;
import com.example.customer.api.dto.CreateAuthSessionRequest;
import com.example.customer.api.dto.CreateCustomerRequest;
import com.example.customer.api.dto.CustomerAuthResponse;
import com.example.customer.api.dto.CustomerPageResponse;
import com.example.customer.api.dto.CustomerResponse;
import com.example.customer.api.dto.RevokeAuthSessionRequest;
import com.example.customer.api.dto.RotateAuthSessionRequest;
import com.example.customer.api.dto.UpdateCustomerRequest;
import com.example.customer.application.AuthStateResult;
import com.example.customer.application.AuthStateCommand;
import com.example.customer.application.AuthenticateCustomerCommand;
import com.example.customer.application.ChangePasswordCommand;
import com.example.customer.application.CreateAuthSessionCommand;
import com.example.customer.application.CreateCustomerCommand;
import com.example.customer.application.CustomerAuthResult;
import com.example.customer.application.CustomerPageResult;
import com.example.customer.application.CustomerResult;
import com.example.customer.application.RevokeAuthSessionCommand;
import com.example.customer.application.RotateAuthSessionCommand;
import com.example.customer.application.UpdateCustomerCommand;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class CustomerMapper {

    public CreateCustomerCommand toCommand(CreateCustomerRequest request) {
        return new CreateCustomerCommand(request.email(), request.name(), request.password());
    }

    public UpdateCustomerCommand toCommand(UpdateCustomerRequest request) {
        return new UpdateCustomerCommand(request.email(), request.name());
    }

    public AuthenticateCustomerCommand toCommand(AuthenticateCustomerRequest request) {
        return new AuthenticateCustomerCommand(request.email(), request.password());
    }

    public ChangePasswordCommand toCommand(ChangePasswordRequest request) {
        return new ChangePasswordCommand(request.currentPassword(), request.newPassword());
    }

    public CreateAuthSessionCommand toCommand(CreateAuthSessionRequest request) {
        return new CreateAuthSessionCommand(
                request.customerId(),
                request.sessionId(),
                request.tokenId(),
                request.authVersion(),
                request.expiresAt()
        );
    }

    public RotateAuthSessionCommand toCommand(RotateAuthSessionRequest request) {
        return new RotateAuthSessionCommand(
                request.customerId(),
                request.sessionId(),
                request.oldTokenId(),
                request.newTokenId(),
                request.authVersion(),
                request.newExpiresAt()
        );
    }

    public RevokeAuthSessionCommand toCommand(RevokeAuthSessionRequest request) {
        return new RevokeAuthSessionCommand(request.customerId(), request.sessionId());
    }

    public AuthStateCommand toCommand(AuthStateRequest request) {
        return new AuthStateCommand(
                request.customerId(),
                request.sessionId(),
                request.authVersion()
        );
    }

    public CustomerResponse toResponse(CustomerResult result) {
        return new CustomerResponse(
                result.customerId(),
                result.email(),
                result.name(),
                result.createdAt(),
                result.updatedAt()
        );
    }

    public CustomerAuthResponse toResponse(CustomerAuthResult result) {
        return new CustomerAuthResponse(
                result.customerId(),
                result.email(),
                result.name(),
                result.createdAt(),
                result.updatedAt(),
                result.authVersion()
        );
    }

    public AuthStateResponse toResponse(AuthStateResult result) {
        return new AuthStateResponse(result.active());
    }

    public CustomerPageResponse toResponse(CustomerPageResult result) {
        List<CustomerResponse> items = result.items().stream()
                .map(this::toResponse)
                .toList();
        return new CustomerPageResponse(
                items,
                result.page(),
                result.size(),
                result.totalElements(),
                result.totalPages()
        );
    }
}
