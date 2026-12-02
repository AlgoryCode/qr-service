package com.ael.algoryqrservice.qrservice.integration.service.ubereats;

import com.ael.algoryqrservice.qrservice.exception.BadRequestException;
import com.ael.algoryqrservice.qrservice.exception.NotFoundException;
import com.ael.algoryqrservice.qrservice.exception.UnauthorizedException;
import com.ael.algoryqrservice.qrservice.integration.ubereats.client.UberEatsClient;
import com.ael.algoryqrservice.qrservice.integration.ubereats.config.UberEatsProperties;
import com.ael.algoryqrservice.qrservice.integration.ubereats.mapper.UberEatsPayloadMapper;
import com.ael.algoryqrservice.qrservice.integration.ubereats.model.UberEatsConnection;
import com.ael.algoryqrservice.qrservice.integration.ubereats.model.UberEatsConnectionStatus;
import com.ael.algoryqrservice.qrservice.integration.ubereats.model.UberEatsOrder;
import com.ael.algoryqrservice.qrservice.integration.ubereats.model.dto.UberEatsDtos;
import com.ael.algoryqrservice.qrservice.integration.ubereats.repository.UberEatsConnectionRepository;
import com.ael.algoryqrservice.qrservice.integration.ubereats.repository.UberEatsOrderRepository;
import com.ael.algoryqrservice.qrservice.integration.ubereats.repository.UberEatsOrderSpecifications;
import com.ael.algoryqrservice.qrservice.print.service.PrintOrderEnqueueService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;
import com.ael.algoryqrservice.qrservice.integration.service.ubereats.UberEatsConnectionService;

@Service
@RequiredArgsConstructor
@Slf4j
public class UberEatsOrderService {

    private static final ZoneId ZONE = ZoneId.of("Europe/Istanbul");

    private final UberEatsConnectionService connectionService;
    private final UberEatsConnectionRepository connectionRepository;
    private final UberEatsOrderRepository orderRepository;
    private final UberEatsClient uberEatsClient;
    private final UberEatsPayloadMapper payloadMapper;
    private final UberEatsProperties properties;
    private final ObjectMapper objectMapper;
    private final PrintOrderEnqueueService printOrderEnqueueService;

    @Transactional(readOnly = true)
    public UberEatsDtos.OrderPageResponse listOrders(
            Long branchId,
            String status,
            LocalDate from,
            LocalDate to,
            int page,
            int size
    ) {
        UberEatsConnection connection = connectionService.requireConnected(branchId);
        int safeSize = Math.max(1, Math.min(size, 50));
        int safePage = Math.max(0, page);
        LocalDateTime fromDt = from == null ? null : from.atStartOfDay();
        LocalDateTime toDt = to == null ? null : to.plusDays(1).atStartOfDay().minusNanos(1);
        Page<UberEatsOrder> result = orderRepository.findAll(
                UberEatsOrderSpecifications.forConnectionListed(
                        connection.getId(),
                        hasText(status) ? status.trim() : null,
                        fromDt,
                        toDt
                ),
                PageRequest.of(safePage, safeSize)
        );
        return UberEatsDtos.OrderPageResponse.builder()
                .content(result.getContent().stream().map(this::toResponse).toList())
                .page(result.getNumber())
                .size(result.getSize())
                .totalElements(result.getTotalElements())
                .totalPages(result.getTotalPages())
                .build();
    }

    @Transactional(readOnly = true)
    public UberEatsDtos.OrderResponse getOrder(Long orderId) {
        return toResponse(requireOwnedOrder(orderId));
    }

    /** Restaurant-side cancel reasons Uber Eats accepts on unsupplied. */
    static final Set<Integer> RESTAURANT_CANCEL_REASONS = Set.of(621, 622, 623, 624, 626, 627);
    /** "Kurye yok" and "Alan dışı" are only for stores that deliver with their own courier. */
    static final Set<Integer> OWN_COURIER_ONLY_REASONS = Set.of(624, 626);

    @Transactional
    public UberEatsDtos.OrderResponse accept(Long orderId, Integer preparationMinutes) {
        int minutes = preparationMinutes != null ? preparationMinutes : properties.getDefaultPreparationMinutes();
        return applyAction(orderId, (credentials, packageId) -> uberEatsClient.acceptOrder(credentials, packageId, minutes),
                "Accepted");
    }

    @Transactional
    public UberEatsDtos.OrderResponse reject(Long orderId, UberEatsDtos.CancelOrderRequest request) {
        return unsupply(orderId, request, "Rejected");
    }

    @Transactional
    public UberEatsDtos.OrderResponse cancel(Long orderId, UberEatsDtos.CancelOrderRequest request) {
        return unsupply(orderId, request, "Cancelled");
    }

    @Transactional
    public UberEatsDtos.OrderResponse markReady(Long orderId) {
        return applyAction(orderId, uberEatsClient::markReady, "Prepared");
    }

    /** Own-courier orders only: the courier left the restaurant. */
    @Transactional
    public UberEatsDtos.OrderResponse markShipped(Long orderId) {
        requireOwnCourier(orderId);
        return applyAction(orderId, uberEatsClient::markShipped, "Shipped");
    }

    /** Own-courier orders only: the courier handed the order over. */
    @Transactional
    public UberEatsDtos.OrderResponse markDelivered(Long orderId) {
        requireOwnCourier(orderId);
        return applyAction(orderId, uberEatsClient::markDelivered, "Delivered");
    }

    private void requireOwnCourier(Long orderId) {
        UberEatsOrder order = orderRepository.findById(orderId)
                .orElseThrow(() -> new NotFoundException("Uber Eats siparişi bulunamadı"));
        if (!isOwnCourier(readRawPayload(order.getRawPayload()))) {
            throw new BadRequestException("Bu siparişi Uber Eats kuryesi taşıyor; yola çıkma ve teslim adımlarını kurye ilerletir");
        }
    }

    private boolean isOwnCourier(JsonNode rawPayload) {
        return rawPayload != null && "STORE".equals(payloadMapper.deliveryModel(rawPayload));
    }

    private UberEatsDtos.OrderResponse unsupply(Long orderId, UberEatsDtos.CancelOrderRequest request, String fullStatus) {
        if (request == null || request.getReasonId() == null || !RESTAURANT_CANCEL_REASONS.contains(request.getReasonId())) {
            throw new BadRequestException("Geçerli bir iptal nedeni seçin");
        }
        UberEatsOrder order = orderRepository.findById(orderId)
                .orElseThrow(() -> new NotFoundException("Uber Eats siparişi bulunamadı"));
        JsonNode rawPayload = readRawPayload(order.getRawPayload());
        if (OWN_COURIER_ONLY_REASONS.contains(request.getReasonId()) && !isOwnCourier(rawPayload)) {
            throw new BadRequestException("Bu iptal nedeni yalnızca kendi kuryesiyle teslim eden restoranlarda kullanılabilir");
        }
        List<String> allItemIds = rawPayload == null ? List.of() : payloadMapper.toOrderItems(rawPayload).stream()
                .flatMap(item -> item.getPackageItemIds().stream())
                .toList();
        List<String> requested = request.getPackageItemIds() == null ? List.of() : request.getPackageItemIds().stream()
                .filter(this::hasText)
                .distinct()
                .toList();
        if (allItemIds.isEmpty()) {
            throw new BadRequestException("Siparişin ürün bilgisi bulunamadı; siparişleri yenileyip tekrar deneyin");
        }
        if (!allItemIds.containsAll(requested)) {
            throw new BadRequestException("Seçilen ürünler bu siparişte yok");
        }
        List<String> itemIds = requested.isEmpty() ? allItemIds : requested;
        boolean whole = itemIds.size() == allItemIds.size();
        int reasonId = request.getReasonId();
        return applyAction(
                orderId,
                (credentials, packageId) -> uberEatsClient.unsupplyOrder(credentials, packageId, itemIds, reasonId),
                whole ? fullStatus : order.getPackageStatus()
        );
    }

    @Transactional
    public void ingestWebhook(String apiKey, JsonNode payload) {
        assertWebhookKey(apiKey);
        List<JsonNode> nodes = payloadMapper.toOrderNodes(payload);
        if (nodes.isEmpty()) {
            throw new BadRequestException("Sipariş yükü okunamadı");
        }
        for (JsonNode node : nodes) {
            UberEatsConnection connection = resolveConnection(node);
            if (connection == null) {
                continue;
            }
            upsertOrder(connection, node);
        }
    }

    @Transactional
    public int reconcileConnected() {
        if (!properties.isPollEnabled()) {
            return 0;
        }
        Instant end = Instant.now();
        Instant start = end.minusSeconds((long) properties.getPollLookbackHours() * 3600L);
        int upserted = 0;
        for (UberEatsConnection connection : connectionRepository.findByStatus(UberEatsConnectionStatus.CONNECTED)) {
            try {
                upserted += syncConnection(connection, start, end);
                connection.setLastSyncedAt(LocalDateTime.now());
                connection.setLastError(null);
                connectionRepository.save(connection);
            } catch (Exception exception) {
                connection.setStatus(UberEatsConnectionStatus.ERROR);
                connection.setLastError(exception.getMessage());
                connectionRepository.save(connection);
                log.warn("Uber Eats sipariş senkronu başarısız connectionId={}", connection.getId());
            }
        }
        return upserted;
    }

    @Transactional(readOnly = true)
    public int syncLookbackHours() {
        return properties.getPollLookbackHours();
    }

    @Transactional
    public UberEatsDtos.SyncOrdersResponse syncOrders(Long branchId, LocalDate from, LocalDate to) {
        UberEatsConnection connection = connectionService.requireConnected(branchId);
        InstantRange range = resolveSyncRange(from, to);
        int upserted = syncConnection(connection, range.start(), range.end());
        connection.setLastSyncedAt(LocalDateTime.now());
        connection.setLastError(null);
        connectionRepository.save(connection);
        return UberEatsDtos.SyncOrdersResponse.builder()
                .upserted(upserted)
                .lookbackHours(properties.getPollLookbackHours())
                .from(from)
                .to(to)
                .build();
    }

    private InstantRange resolveSyncRange(LocalDate from, LocalDate to) {
        if (from != null || to != null) {
            LocalDate endDate = to != null ? to : LocalDate.now(ZONE);
            LocalDate startDate = from != null ? from : endDate.minusDays(29);
            if (startDate.isAfter(endDate)) {
                throw new BadRequestException("Başlangıç tarihi bitiş tarihinden sonra olamaz");
            }
            return new InstantRange(
                    startDate.atStartOfDay(ZONE).toInstant(),
                    endDate.plusDays(1).atStartOfDay(ZONE).toInstant().minusMillis(1)
            );
        }
        Instant end = Instant.now();
        return new InstantRange(end.minusSeconds((long) properties.getPollLookbackHours() * 3600L), end);
    }

    private record InstantRange(Instant start, Instant end) {
    }

    private int syncConnection(UberEatsConnection connection, Instant start, Instant end) {
        int upserted = 0;
        for (JsonNode node : uberEatsClient.listAllOrders(connectionService.decrypt(connection), start, end)) {
            if (upsertOrder(connection, node) != null) {
                upserted++;
            }
        }
        return upserted;
    }

    public UberEatsOrder upsertOrder(UberEatsConnection connection, JsonNode node) {
        String externalId = payloadMapper.externalOrderId(node);
        if (!hasText(externalId)) {
            return null;
        }
        var existing = orderRepository.findByConnectionIdAndExternalOrderId(connection.getId(), externalId);
        boolean isNew = existing.isEmpty();
        UberEatsOrder order = existing.orElseGet(() -> UberEatsOrder.builder()
                .connectionId(connection.getId())
                .externalOrderId(externalId)
                .build());
        order.setPackageStatus(payloadMapper.packageStatus(node));
        order.setTotalAmount(payloadMapper.totalAmount(node));
        order.setCurrency(payloadMapper.currency(node));
        order.setCustomerName(payloadMapper.customerName(node));
        order.setCustomerPhone(payloadMapper.customerPhone(node));
        order.setDeliveryAddress(payloadMapper.deliveryAddress(node));
        order.setNote(payloadMapper.note(node));
        order.setPackageCreatedAt(payloadMapper.packageCreatedAt(node));
        List<UberEatsDtos.OrderItemResponse> items = payloadMapper.toOrderItems(node);
        order.setItemsJson(writeJson(items));
        order.setRawPayload(node.toString());
        UberEatsOrder saved = orderRepository.save(order);
        if (isNew) {
            printOrderEnqueueService.enqueueUberEatsOrder(connection.getMerchantId(), null, saved, items);
        }
        return saved;
    }

    /** An order of any of the current merchant's connections; each branch has its own (see V168). */
    private UberEatsOrder requireOwnedOrder(Long orderId) {
        UberEatsOrder order = orderRepository.findById(orderId)
                .orElseThrow(() -> new NotFoundException("Uber Eats siparişi bulunamadı"));
        connectionService.requireConnectedById(order.getConnectionId());
        return order;
    }

    private UberEatsDtos.OrderResponse applyAction(
            Long orderId,
            OrderAction action,
            String localStatus
    ) {
        UberEatsOrder order = orderRepository.findById(orderId)
                .orElseThrow(() -> new NotFoundException("Uber Eats siparişi bulunamadı"));
        UberEatsConnection connection = connectionService.requireConnectedById(order.getConnectionId());
        action.apply(connectionService.decrypt(connection), order.getExternalOrderId());
        order.setPackageStatus(localStatus);
        return toResponse(orderRepository.save(order));
    }

    private UberEatsConnection resolveConnection(JsonNode node) {
        String restaurantId = payloadMapper.restaurantId(node);
        if (hasText(restaurantId)) {
            List<UberEatsConnection> matches = connectionRepository.findByRestaurantId(restaurantId);
            if (!matches.isEmpty()) {
                return matches.getFirst();
            }
        }
        String sellerId = payloadMapper.sellerId(node);
        if (hasText(sellerId)) {
            List<UberEatsConnection> matches = connectionRepository.findBySellerId(sellerId);
            if (!matches.isEmpty()) {
                return matches.getFirst();
            }
        }
        return null;
    }

    private void assertWebhookKey(String apiKey) {
        String expected = properties.getWebhookApiKey();
        if (!hasText(expected)) {
            return;
        }
        if (!expected.equals(apiKey)) {
            throw new UnauthorizedException("Webhook anahtarı geçersiz");
        }
    }

    private UberEatsDtos.OrderResponse toResponse(UberEatsOrder order) {
        JsonNode rawPayload = readRawPayload(order.getRawPayload());
        List<UberEatsDtos.OrderItemResponse> items = readItems(order.getItemsJson());
        if (rawPayload != null) {
            // The raw payload carries packageItemIds (needed to cancel), which older stored item rows lack.
            List<UberEatsDtos.OrderItemResponse> fresh = payloadMapper.toOrderItems(rawPayload);
            if (!fresh.isEmpty() || items.isEmpty() || items.stream().allMatch(this::itemMissingDetail)) {
                items = fresh;
            }
        }

        String orderNumber = rawPayload != null ? payloadMapper.orderNumber(rawPayload) : null;
        String deliveryType = rawPayload != null ? payloadMapper.deliveryType(rawPayload) : null;
        String paymentMethod = rawPayload != null ? payloadMapper.paymentMethod(rawPayload) : null;

        return UberEatsDtos.OrderResponse.builder()
                .id(order.getId())
                .externalOrderId(order.getExternalOrderId())
                .orderNumber(orderNumber)
                .deliveryType(deliveryType)
                .deliveryModel(rawPayload != null ? payloadMapper.deliveryModel(rawPayload) : null)
                .storePickup(rawPayload != null ? payloadMapper.storePickup(rawPayload) : null)
                .paymentMethod(paymentMethod)
                .packageStatus(order.getPackageStatus())
                .totalAmount(order.getTotalAmount())
                .currency(order.getCurrency())
                .customerName(order.getCustomerName())
                .customerPhone(order.getCustomerPhone())
                .callCenterPhone(rawPayload != null ? payloadMapper.callCenterPhone(rawPayload) : null)
                .customerPinCode(rawPayload != null ? payloadMapper.customerPinCode(rawPayload) : null)
                .uberPackageId(rawPayload != null ? payloadMapper.uberPackageId(rawPayload) : null)
                .deliveryAddress(order.getDeliveryAddress())
                .note(order.getNote())
                .packageCreatedAt(order.getPackageCreatedAt())
                .updatedAt(order.getUpdatedAt())
                .items(items)
                .build();
    }

    private boolean itemMissingDetail(UberEatsDtos.OrderItemResponse item) {
        return item.getProductName() == null
                || item.getProductName().isBlank()
                || item.getDetail() == null
                || item.getDetail().isBlank();
    }

    private JsonNode readRawPayload(String rawPayload) {
        if (!hasText(rawPayload)) {
            return null;
        }
        try {
            return objectMapper.readTree(rawPayload);
        } catch (JsonProcessingException exception) {
            return null;
        }
    }

    private List<UberEatsDtos.OrderItemResponse> readItems(String json) {
        if (!hasText(json)) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<>() {
            });
        } catch (JsonProcessingException exception) {
            return List.of();
        }
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            return "[]";
        }
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    @FunctionalInterface
    private interface OrderAction {
        void apply(UberEatsDtos.Credentials credentials, String orderId);
    }
}
