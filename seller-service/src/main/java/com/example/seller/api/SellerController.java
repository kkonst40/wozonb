package com.example.seller.api;

import com.example.seller.api.dto.AuthStateRequest;
import com.example.seller.api.dto.AuthenticateSellerRequest;
import com.example.seller.api.dto.ChangePasswordRequest;
import com.example.seller.api.dto.CreateAuthSessionRequest;
import com.example.seller.api.dto.CreateSellerRequest;
import com.example.seller.api.dto.RevokeAuthSessionRequest;
import com.example.seller.api.dto.RotateAuthSessionRequest;
import com.example.seller.api.dto.SellerAuthResponse;
import com.example.seller.api.dto.SellerAuthStateResponse;
import com.example.seller.api.dto.SellerPageResponse;
import com.example.seller.api.dto.SellerResponse;
import com.example.seller.api.dto.UpdateSellerRequest;
import com.example.seller.application.SellerAuthService;
import com.example.seller.application.SellerService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.UUID;

@RestController
@RequestMapping("/v1/sellers")
@Validated
public class SellerController {

    private final SellerService sellerService;
    private final SellerAuthService sellerAuthService;
    private final SellerMapper sellerMapper;

    public SellerController(
            SellerService sellerService,
            SellerAuthService sellerAuthService,
            SellerMapper sellerMapper
    ) {
        this.sellerService = sellerService;
        this.sellerAuthService = sellerAuthService;
        this.sellerMapper = sellerMapper;
    }

    @PostMapping
    public ResponseEntity<SellerResponse> create(@Valid @RequestBody CreateSellerRequest request) {
        SellerResponse response = sellerMapper.toResponse(
                sellerService.create(sellerMapper.toCommand(request))
        );
        return ResponseEntity
                .created(URI.create("/v1/sellers/" + response.sellerId()))
                .body(response);
    }

    @PostMapping("/authenticate")
    public SellerAuthResponse authenticate(
            @Valid @RequestBody AuthenticateSellerRequest request
    ) {
        return sellerMapper.toAuthResponse(
                sellerAuthService.authenticate(sellerMapper.toCommand(request))
        );
    }

    @GetMapping("/by-email")
    public SellerResponse getByEmail(@RequestParam String email) {
        return sellerMapper.toResponse(sellerService.getByEmail(email));
    }

    @GetMapping("/{sellerId}")
    public SellerResponse get(@PathVariable UUID sellerId) {
        return sellerMapper.toResponse(sellerService.get(sellerId));
    }

    @GetMapping
    public SellerPageResponse list(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        Pageable pageable = PageRequest.of(
                page,
                size,
                Sort.by(Sort.Direction.DESC, "createdAt")
                        .and(Sort.by(Sort.Direction.ASC, "sellerId"))
        );
        return sellerMapper.toResponse(sellerService.list(pageable));
    }

    @PutMapping("/{sellerId}")
    public SellerResponse update(
            @PathVariable UUID sellerId,
            @Valid @RequestBody UpdateSellerRequest request
    ) {
        return sellerMapper.toResponse(
                sellerService.update(sellerId, sellerMapper.toCommand(request))
        );
    }

    @PutMapping("/{sellerId}/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changePassword(
            @PathVariable UUID sellerId,
            @Valid @RequestBody ChangePasswordRequest request
    ) {
        sellerAuthService.changePassword(sellerId, sellerMapper.toCommand(request));
    }

    @PostMapping("/auth-sessions")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void createAuthSession(
            @Valid @RequestBody CreateAuthSessionRequest request
    ) {
        sellerAuthService.createAuthSession(sellerMapper.toCommand(request));
    }

    @PostMapping("/auth-sessions/rotate")
    public SellerAuthResponse rotateAuthSession(
            @Valid @RequestBody RotateAuthSessionRequest request
    ) {
        return sellerMapper.toAuthResponse(
                sellerAuthService.rotateAuthSession(sellerMapper.toCommand(request))
        );
    }

    @PostMapping("/auth-sessions/revoke")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revokeAuthSession(
            @Valid @RequestBody RevokeAuthSessionRequest request
    ) {
        sellerAuthService.revokeAuthSession(sellerMapper.toCommand(request));
    }

    @PostMapping("/auth-state")
    public SellerAuthStateResponse authState(
            @Valid @RequestBody AuthStateRequest request
    ) {
        return new SellerAuthStateResponse(
                sellerAuthService.isAuthStateActive(sellerMapper.toCommand(request))
        );
    }
}
