package com.ael.algoryqrservice.qrservice.integration.ubereats.controller;

import com.ael.algoryqrservice.qrservice.integration.ubereats.model.dto.UberEatsDtos;
import com.ael.algoryqrservice.qrservice.integration.service.ubereats.UberEatsConnectionService;
import com.ael.algoryqrservice.qrservice.integration.service.ubereats.UberEatsMenuCommandService;
import com.ael.algoryqrservice.qrservice.integration.service.ubereats.UberEatsMenuQueryService;
import com.ael.algoryqrservice.qrservice.integration.service.ubereats.UberEatsStoreService;
import com.ael.algoryqrservice.qrservice.integration.service.ubereats.UberEatsOrderService;
import com.ael.algoryqrservice.qrservice.integration.service.ubereats.UberEatsProductCommandService;
import com.ael.algoryqrservice.qrservice.security.FeatureKey;
import com.ael.algoryqrservice.qrservice.security.RequiresFeature;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import com.ael.algoryqrservice.qrservice.product.dto.ProductResponse;

@RestController
@RequestMapping("/api/v1/integrations/ubereats")
@RequiredArgsConstructor
@RequiresFeature(FeatureKey.QR_MENU)
public class UberEatsController {

    private final UberEatsConnectionService connectionService;
    private final UberEatsMenuQueryService menuQueryService;
    private final UberEatsOrderService orderService;
    private final UberEatsProductCommandService productCommandService;
    private final UberEatsMenuCommandService menuCommandService;
    private final UberEatsStoreService storeService;

    @GetMapping("/connections")
    public ResponseEntity<List<UberEatsDtos.ConnectionResponse>> listConnections() {
        return ResponseEntity.ok(connectionService.listMine());
    }

    @GetMapping("/connections/me")
    public ResponseEntity<UberEatsDtos.ConnectionResponse> getConnection(@RequestParam(required = false) Long branchId) {
        return ResponseEntity.ok(connectionService.getMine(branchId));
    }

    @PutMapping("/connections")
    public ResponseEntity<UberEatsDtos.ConnectionResponse> upsert(
            @Valid @RequestBody UberEatsDtos.UpsertConnectionRequest request,
            @RequestParam(required = false) Long branchId
    ) {
        return ResponseEntity.ok(connectionService.upsert(request, branchId));
    }

    @PutMapping("/connections/me/branch")
    public ResponseEntity<UberEatsDtos.ConnectionResponse> assignBranch(
            @RequestBody UberEatsDtos.BranchRequest request
    ) {
        return ResponseEntity.ok(connectionService.assignBranch(request.getBranchId()));
    }

    @DeleteMapping("/connections/me")
    public ResponseEntity<UberEatsDtos.ConnectionResponse> disconnect(@RequestParam(required = false) Long branchId) {
        return ResponseEntity.ok(connectionService.disconnect(branchId));
    }

    @GetMapping("/restaurants")
    public ResponseEntity<List<UberEatsDtos.RestaurantResponse>> restaurants(@RequestParam(required = false) Long branchId) {
        return ResponseEntity.ok(connectionService.listRestaurants(branchId));
    }

    @GetMapping("/products")
    public ResponseEntity<UberEatsDtos.ProductPageResponse> products(
            @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return ResponseEntity.ok(menuQueryService.listProducts(q, page, size));
    }

    @PostMapping("/products")
    public ResponseEntity<UberEatsDtos.ProductResponse> createProduct(
            @Valid @RequestBody UberEatsDtos.CreateProductRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(productCommandService.create(request));
    }

    @PutMapping("/products/{productId}")
    public ResponseEntity<UberEatsDtos.ProductResponse> updateProduct(
            @PathVariable String productId,
            @Valid @RequestBody UberEatsDtos.CreateProductRequest request
    ) {
        return ResponseEntity.ok(productCommandService.update(productId, request));
    }

    @GetMapping("/orders")
    public ResponseEntity<UberEatsDtos.OrderPageResponse> orders(
            @RequestParam(required = false) Long branchId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return ResponseEntity.ok(orderService.listOrders(branchId, status, from, to, page, size));
    }

    @PostMapping("/orders/sync")
    public ResponseEntity<UberEatsDtos.SyncOrdersResponse> syncOrders(
            @RequestParam(required = false) Long branchId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to
    ) {
        return ResponseEntity.ok(orderService.syncOrders(branchId, from, to));
    }

    @GetMapping("/orders/{orderId}")
    public ResponseEntity<UberEatsDtos.OrderResponse> order(@PathVariable Long orderId) {
        return ResponseEntity.ok(orderService.getOrder(orderId));
    }

    @PostMapping("/orders/{orderId}/accept")
    public ResponseEntity<UberEatsDtos.OrderResponse> accept(
            @PathVariable Long orderId,
            @Valid @RequestBody(required = false) UberEatsDtos.AcceptOrderRequest request
    ) {
        return ResponseEntity.ok(orderService.accept(orderId, request == null ? null : request.getPreparationMinutes()));
    }

    @PostMapping("/orders/{orderId}/reject")
    public ResponseEntity<UberEatsDtos.OrderResponse> reject(
            @PathVariable Long orderId,
            @RequestBody(required = false) UberEatsDtos.CancelOrderRequest request
    ) {
        return ResponseEntity.ok(orderService.reject(orderId, request));
    }

    @PostMapping("/orders/{orderId}/cancel")
    public ResponseEntity<UberEatsDtos.OrderResponse> cancel(
            @PathVariable Long orderId,
            @RequestBody(required = false) UberEatsDtos.CancelOrderRequest request
    ) {
        return ResponseEntity.ok(orderService.cancel(orderId, request));
    }

    @PostMapping("/orders/{orderId}/ready")
    public ResponseEntity<UberEatsDtos.OrderResponse> ready(@PathVariable Long orderId) {
        return ResponseEntity.ok(orderService.markReady(orderId));
    }

    @PostMapping("/orders/{orderId}/shipped")
    public ResponseEntity<UberEatsDtos.OrderResponse> shipped(@PathVariable Long orderId) {
        return ResponseEntity.ok(orderService.markShipped(orderId));
    }

    @PostMapping("/orders/{orderId}/delivered")
    public ResponseEntity<UberEatsDtos.OrderResponse> delivered(@PathVariable Long orderId) {
        return ResponseEntity.ok(orderService.markDelivered(orderId));
    }

    @GetMapping("/store")
    public ResponseEntity<UberEatsDtos.StoreResponse> store(@RequestParam(required = false) Long branchId) {
        return ResponseEntity.ok(storeService.getStore(branchId));
    }

    @PutMapping("/store/status")
    public ResponseEntity<UberEatsDtos.StoreResponse> storeStatus(
            @RequestParam(required = false) Long branchId,
            @Valid @RequestBody UberEatsDtos.StoreStatusRequest request
    ) {
        return ResponseEntity.ok(storeService.setOpen(branchId, request.getOpen()));
    }

    @PutMapping("/store/working-hours")
    public ResponseEntity<UberEatsDtos.StoreResponse> workingHours(
            @RequestParam(required = false) Long branchId,
            @Valid @RequestBody UberEatsDtos.WorkingHoursRequest request
    ) {
        return ResponseEntity.ok(storeService.setWorkingHours(branchId, request.getWorkingHours()));
    }

    @PutMapping("/store/delivery-time")
    public ResponseEntity<UberEatsDtos.StoreResponse> deliveryTime(
            @RequestParam(required = false) Long branchId,
            @Valid @RequestBody UberEatsDtos.DeliveryTimeRequest request
    ) {
        return ResponseEntity.ok(storeService.setDeliveryTime(branchId, request.getMin(), request.getMax()));
    }

    @GetMapping("/menu/sections")
    public ResponseEntity<List<UberEatsDtos.SectionResponse>> sections(@RequestParam(required = false) Long branchId) {
        return ResponseEntity.ok(menuCommandService.listSections(branchId));
    }

    @PutMapping("/menu/sections/{sectionId}/status")
    public ResponseEntity<Void> sectionStatus(
            @PathVariable String sectionId,
            @RequestParam(required = false) Long branchId,
            @Valid @RequestBody UberEatsDtos.SaleStatusRequest request
    ) {
        menuCommandService.setSectionActive(branchId, sectionId, request.getActive());
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/products/{productId}/status")
    public ResponseEntity<Void> productStatus(
            @PathVariable String productId,
            @RequestParam(required = false) Long branchId,
            @Valid @RequestBody UberEatsDtos.SaleStatusRequest request
    ) {
        menuCommandService.setProductActive(branchId, productId, request.getActive());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/products/prices")
    public ResponseEntity<UberEatsDtos.BatchResponse> updatePrices(
            @RequestParam(required = false) Long branchId,
            @Valid @RequestBody UberEatsDtos.PriceUpdateRequest request
    ) {
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(menuCommandService.updatePrices(branchId, request.getItems()));
    }

    @GetMapping("/products/prices/{batchRequestId}")
    public ResponseEntity<UberEatsDtos.BatchResponse> priceBatch(
            @PathVariable String batchRequestId,
            @RequestParam(required = false) Long branchId
    ) {
        return ResponseEntity.ok(menuCommandService.getBatch(branchId, batchRequestId));
    }
}
