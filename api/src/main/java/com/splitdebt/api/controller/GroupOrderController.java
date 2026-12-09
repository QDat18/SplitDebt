/**
 * Trách nhiệm file: API endpoints cho tính năng Đặt đơn nhóm liên kết GrabFood / ShopeeFood.
 */

package com.splitdebt.api.controller;

import com.splitdebt.api.dto.ApiResponse;
import com.splitdebt.api.entity.enums.ShippingSplitMode;
import com.splitdebt.api.exception.UserNotFoundException;
import com.splitdebt.api.repository.UserRepository;
import com.splitdebt.api.service.GroupAccessService;
import com.splitdebt.api.service.GroupOrderService;
import com.splitdebt.api.service.llm.GroupOrderLlmParser;
import com.splitdebt.api.service.llm.OrderParseDto;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@Tag(name = "7. Group Orders", description = "Đặt đơn nhóm (GrabFood / ShopeeFood)")
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class GroupOrderController {

    private final GroupOrderService groupOrderService;
    private final UserRepository userRepository;
    private final GroupAccessService groupAccessService;
    private final GroupOrderLlmParser groupOrderLlmParser;

    private Long currentUserId() {
        String email = SecurityContextHolder.getContext().getAuthentication().getName();
        return userRepository.findByEmail(email)
                .orElseThrow(() -> new UserNotFoundException("Không tìm thấy tài khoản"))
                .getId();
    }

    @GetMapping("/groups/{groupId}/orders")
    public ResponseEntity<ApiResponse<List<GroupOrderService.GroupOrderDto>>> listOrders(
            @PathVariable Long groupId) {
        return ResponseEntity.ok(ApiResponse.ok(groupOrderService.listGroupOrders(groupId, currentUserId())));
    }

    @PostMapping("/groups/{groupId}/orders")
    public ResponseEntity<ApiResponse<GroupOrderService.GroupOrderDto>> createOrder(
            @PathVariable Long groupId,
            @RequestBody CreateOrderRequest request) {
        var dto = groupOrderService.createSession(
                groupId,
                request.getStoreName(),
                request.getSourceUrl(),
                request.getShippingSplitMode(),
                request.getDeadlineMinutes(),
                currentUserId()
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(dto));
    }

    @PostMapping("/groups/{groupId}/orders/parse-text")
    public ResponseEntity<ApiResponse<OrderParseDto>> parseOrderText(
            @PathVariable Long groupId,
            @RequestBody Map<String, String> body) {
        Long userId = currentUserId();
        groupAccessService.requireActiveMember(groupId, userId);
        String text = body == null ? "" : body.getOrDefault("text", "");
        return ResponseEntity.ok(ApiResponse.ok(groupOrderLlmParser.parse(groupId, userId, text).orElse(null)));
    }

    @PostMapping("/orders/{orderId}/items")
    public ResponseEntity<ApiResponse<GroupOrderService.GroupOrderDto>> addItem(
            @PathVariable Long orderId,
            @RequestBody AddOrderItemRequest request) {
        var dto = groupOrderService.addItem(
                orderId,
                request.getItemName(),
                request.getQuantity(),
                request.getUnitPrice(),
                request.getNote(),
                currentUserId()
        );
        return ResponseEntity.ok(ApiResponse.ok(dto));
    }

    @DeleteMapping("/orders/{orderId}/items/{itemId}")
    public ResponseEntity<ApiResponse<GroupOrderService.GroupOrderDto>> removeItem(
            @PathVariable Long orderId,
            @PathVariable Long itemId) {
        return ResponseEntity.ok(ApiResponse.ok(groupOrderService.removeItem(orderId, itemId, currentUserId())));
    }

    @PostMapping("/orders/{orderId}/lock")
    public ResponseEntity<ApiResponse<GroupOrderService.GroupOrderDto>> lockOrder(
            @PathVariable Long orderId,
            @RequestParam(defaultValue = "true") boolean locked) {
        return ResponseEntity.ok(ApiResponse.ok(groupOrderService.setLockState(orderId, locked, currentUserId())));
    }

    @PostMapping("/orders/{orderId}/convert")
    public ResponseEntity<ApiResponse<?>> convertOrder(
            @PathVariable Long orderId,
            @RequestBody ConvertOrderRequest request) {
        var res = groupOrderService.convertOrder(
                orderId,
                request.getShippingFee(),
                request.getFreeshipDiscount(),
                request.getOrderDiscount(),
                request.getShippingSplitMode(),
                request.getDiscountSplitMode(),
                Boolean.TRUE.equals(request.getPayFromGroupFund()),
                currentUserId()
        );
        return ResponseEntity.ok(ApiResponse.ok(res));
    }

    @Data
    public static class CreateOrderRequest {
        private String storeName;
        private String sourceUrl;
        private ShippingSplitMode shippingSplitMode;
        private Integer deadlineMinutes;
    }

    @Data
    public static class AddOrderItemRequest {
        private String itemName;
        private Integer quantity;
        private BigDecimal unitPrice;
        private String note;
    }

    @Data
    public static class ConvertOrderRequest {
        private BigDecimal shippingFee;
        private BigDecimal freeshipDiscount;
        private BigDecimal orderDiscount;
        private ShippingSplitMode shippingSplitMode;
        private ShippingSplitMode discountSplitMode;
        private Boolean payFromGroupFund;
    }
}

