package com.example.product.api;

import com.example.product.api.dto.CreateReservationRequest;
import com.example.product.api.dto.ReservationResponse;
import com.example.product.application.InventoryReservationService;
import com.example.product.application.ReservationResult;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.UUID;

@RestController
@RequestMapping("/api/inventory/reservations")
public class InventoryController {

    private final InventoryReservationService inventoryReservationService;
    private final ProductMapper productMapper;

    public InventoryController(
            InventoryReservationService inventoryReservationService,
            ProductMapper productMapper
    ) {
        this.inventoryReservationService = inventoryReservationService;
        this.productMapper = productMapper;
    }

    @PostMapping
    public ResponseEntity<ReservationResponse> reserve(
            @Valid @RequestBody CreateReservationRequest request
    ) {
        ReservationResult result = inventoryReservationService.reserve(
                productMapper.toCommand(request)
        );
        HttpStatus status = result.replayed() ? HttpStatus.OK : HttpStatus.CREATED;
        ReservationResponse response = productMapper.toResponse(result);
        return ResponseEntity.status(status)
                .location(URI.create("/api/inventory/reservations/" + result.orderId()))
                .body(response);
    }

    @GetMapping("/{orderId}")
    public ReservationResponse get(@PathVariable UUID orderId) {
        return productMapper.toResponse(inventoryReservationService.get(orderId));
    }

    @PostMapping("/{orderId}/confirm")
    public ReservationResponse confirm(@PathVariable UUID orderId) {
        return productMapper.toResponse(inventoryReservationService.confirm(orderId));
    }

    @PostMapping("/{orderId}/release")
    public ReservationResponse release(@PathVariable UUID orderId) {
        return productMapper.toResponse(inventoryReservationService.release(orderId));
    }
}
