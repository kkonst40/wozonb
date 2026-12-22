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
import com.example.customer.application.CustomerService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.UUID;

@RestController
@RequestMapping("/v1/customers")
@Validated
public class CustomerController {

    private final CustomerService customerService;
    private final CustomerMapper customerMapper;

    public CustomerController(CustomerService customerService, CustomerMapper customerMapper) {
        this.customerService = customerService;
        this.customerMapper = customerMapper;
    }

    @PostMapping
    public ResponseEntity<CustomerResponse> create(@Valid @RequestBody CreateCustomerRequest request) {
        CustomerResponse response = customerMapper.toResponse(
                customerService.create(customerMapper.toCommand(request))
        );
        return ResponseEntity
                .created(URI.create("/v1/customers/" + response.customerId()))
                .body(response);
    }

    @PostMapping("/authenticate")
    public CustomerAuthResponse authenticate(@RequestBody AuthenticateCustomerRequest request) {
        return customerMapper.toResponse(
                customerService.authenticate(customerMapper.toCommand(request))
        );
    }

    @PutMapping("/{customerId}/password")
    public ResponseEntity<Void> changePassword(
            @PathVariable UUID customerId,
            @RequestBody ChangePasswordRequest request
    ) {
        customerService.changePassword(customerId, customerMapper.toCommand(request));
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/auth-sessions")
    public ResponseEntity<Void> createAuthSession(
            @RequestBody CreateAuthSessionRequest request
    ) {
        customerService.createAuthSession(customerMapper.toCommand(request));
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/auth-sessions/rotate")
    public CustomerAuthResponse rotateAuthSession(
            @RequestBody RotateAuthSessionRequest request
    ) {
        return customerMapper.toResponse(
                customerService.rotateAuthSession(customerMapper.toCommand(request))
        );
    }

    @PostMapping("/auth-sessions/revoke")
    public ResponseEntity<Void> revokeAuthSession(
            @RequestBody RevokeAuthSessionRequest request
    ) {
        customerService.revokeAuthSession(customerMapper.toCommand(request));
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/auth-state")
    public AuthStateResponse authState(@RequestBody AuthStateRequest request) {
        return customerMapper.toResponse(
                customerService.authState(customerMapper.toCommand(request))
        );
    }

    @GetMapping("/by-email")
    public CustomerResponse getByEmail(@RequestParam String email) {
        return customerMapper.toResponse(customerService.getByEmail(email));
    }

    @GetMapping("/{customerId}")
    public CustomerResponse get(@PathVariable UUID customerId) {
        return customerMapper.toResponse(customerService.get(customerId));
    }

    @GetMapping
    public CustomerPageResponse list(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        Pageable pageable = PageRequest.of(
                page,
                size,
                Sort.by(Sort.Direction.DESC, "createdAt")
                        .and(Sort.by(Sort.Direction.ASC, "customerId"))
        );
        return customerMapper.toResponse(customerService.list(pageable));
    }

    @PutMapping("/{customerId}")
    public CustomerResponse update(
            @PathVariable UUID customerId,
            @Valid @RequestBody UpdateCustomerRequest request
    ) {
        return customerMapper.toResponse(
                customerService.update(customerId, customerMapper.toCommand(request))
        );
    }
}
