package com.example.cart.api;

import com.example.cart.api.dto.AddCartItemRequest;
import com.example.cart.api.dto.CartItemResponse;
import com.example.cart.api.dto.CartResponse;
import com.example.cart.api.dto.MergeCartRequest;
import com.example.cart.api.dto.SetCartItemRequest;
import com.example.cart.application.AddCartItemCommand;
import com.example.cart.application.CartItemResult;
import com.example.cart.application.CartResult;
import com.example.cart.application.MergeCartCommand;
import com.example.cart.application.SetCartItemCommand;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class CartMapper {

    public AddCartItemCommand toCommand(AddCartItemRequest request) {
        return new AddCartItemCommand(
                request.productId(),
                request.quantity(),
                request.currency()
        );
    }

    public SetCartItemCommand toCommand(SetCartItemRequest request) {
        return new SetCartItemCommand(
                request.quantity(),
                request.currency()
        );
    }

    public MergeCartCommand toCommand(MergeCartRequest request) {
        List<MergeCartCommand.MergeCartItemCommand> items = request.items().stream()
                .map(item -> new MergeCartCommand.MergeCartItemCommand(
                        item.productId(),
                        item.quantity()
                ))
                .toList();
        return new MergeCartCommand(request.currency(), items);
    }

    public CartResponse toResponse(CartResult result) {
        List<CartItemResponse> items = result.items().stream()
                .map(this::toResponse)
                .toList();
        return new CartResponse(
                result.customerId(),
                result.currency(),
                items,
                result.totalQuantity(),
                result.updatedAt()
        );
    }

    private CartItemResponse toResponse(CartItemResult item) {
        return new CartItemResponse(
                item.productId(),
                item.quantity(),
                item.addedAt(),
                item.updatedAt()
        );
    }
}
