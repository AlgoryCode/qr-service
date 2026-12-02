package com.ael.algoryqrservice.qrservice.integration.ubereats.service;

import com.ael.algoryqrservice.qrservice.integration.service.ubereats.UberEatsOrderService;
import com.ael.algoryqrservice.qrservice.integration.service.ubereats.UberEatsConnectionService;
import com.ael.algoryqrservice.qrservice.exception.UnauthorizedException;
import com.ael.algoryqrservice.qrservice.integration.ubereats.client.UberEatsClient;
import com.ael.algoryqrservice.qrservice.integration.ubereats.config.UberEatsProperties;
import com.ael.algoryqrservice.qrservice.integration.ubereats.mapper.UberEatsPayloadMapper;
import com.ael.algoryqrservice.qrservice.integration.ubereats.model.UberEatsConnection;
import com.ael.algoryqrservice.qrservice.integration.ubereats.model.UberEatsOrder;
import com.ael.algoryqrservice.qrservice.integration.ubereats.repository.UberEatsConnectionRepository;
import com.ael.algoryqrservice.qrservice.integration.ubereats.repository.UberEatsOrderRepository;
import com.ael.algoryqrservice.qrservice.print.service.PrintOrderEnqueueService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UberEatsOrderServiceTest {

    @Mock
    private UberEatsConnectionService connectionService;
    @Mock
    private UberEatsConnectionRepository connectionRepository;
    @Mock
    private UberEatsOrderRepository orderRepository;
    @Mock
    private UberEatsClient UberEatsClient;
    @Mock
    private PrintOrderEnqueueService printOrderEnqueueService;

    private UberEatsOrderService orderService;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final AtomicLong ids = new AtomicLong(1);

    @BeforeEach
    void setUp() {
        UberEatsProperties properties = new UberEatsProperties();
        properties.setWebhookApiKey("hook-secret");
        properties.setPollEnabled(false);
        orderService = new UberEatsOrderService(
                connectionService,
                connectionRepository,
                orderRepository,
                UberEatsClient,
                new UberEatsPayloadMapper(),
                properties,
                objectMapper,
                printOrderEnqueueService
        );
        org.mockito.Mockito.lenient().when(orderRepository.save(any(UberEatsOrder.class))).thenAnswer(invocation -> {
            UberEatsOrder order = invocation.getArgument(0);
            if (order.getId() == null) {
                order.setId(ids.getAndIncrement());
            }
            return order;
        });
    }

    @Test
    void ingestWebhook_whenSameOrderTwice_thenSingleUpsert() throws Exception {
        UberEatsConnection connection = connection(7L, "r-1");
        when(connectionRepository.findByRestaurantId("r-1")).thenReturn(List.of(connection));
        when(orderRepository.findByConnectionIdAndExternalOrderId(anyLong(), anyString()))
                .thenReturn(Optional.empty())
                .thenAnswer(invocation -> Optional.of(savedOrder(connection.getId(), invocation.getArgument(1))));
        JsonNode payload = objectMapper.readTree("""
                { "id": "ord-1", "restaurantId": "r-1", "packageStatus": "Created", "totalPrice": 90 }
                """);

        orderService.ingestWebhook("hook-secret", payload);
        orderService.ingestWebhook("hook-secret", payload);

        ArgumentCaptor<UberEatsOrder> captor = ArgumentCaptor.forClass(UberEatsOrder.class);
        verify(orderRepository, times(2)).save(captor.capture());
        assertThat(captor.getAllValues()).allMatch(order -> "ord-1".equals(order.getExternalOrderId()));
        assertThat(captor.getAllValues()).allMatch(order -> connection.getId().equals(order.getConnectionId()));
    }

    @Test
    void ingestWebhook_whenWrongKey_thenUnauthorized() throws Exception {
        JsonNode payload = objectMapper.readTree("{ \"id\": \"ord-1\" }");
        assertThatThrownBy(() -> orderService.ingestWebhook("wrong", payload))
                .isInstanceOf(UnauthorizedException.class);
        verify(orderRepository, never()).save(any());
    }

    private static final String STORE_PACKAGE = """
            { "id": "pkg-1", "deliveryType": "%s", "packageStatus": "Picking",
              "lines": [
                { "productId": 1, "name": "Adana", "items": [ { "packageItemId": "i-1" }, { "packageItemId": "i-2" } ] },
                { "productId": 2, "name": "Ayran", "items": [ { "packageItemId": "i-3" } ] }
              ] }
            """;

    private UberEatsOrder orderWithPayload(String deliveryType) {
        UberEatsOrder order = UberEatsOrder.builder()
                .id(5L)
                .connectionId(7L)
                .externalOrderId("pkg-1")
                .packageStatus("Picking")
                .rawPayload(STORE_PACKAGE.formatted(deliveryType))
                .build();
        when(orderRepository.findById(5L)).thenReturn(Optional.of(order));
        org.mockito.Mockito.lenient().when(connectionService.requireConnectedById(7L)).thenReturn(connection(7L, "r-1"));
        return order;
    }

    @Test
    void cancel_withoutItems_cancelsEveryItemWithTheReason() {
        orderWithPayload("GO");

        var response = orderService.cancel(5L, new com.ael.algoryqrservice.qrservice.integration.ubereats.model.dto.UberEatsDtos.CancelOrderRequest(621, null));

        verify(UberEatsClient).unsupplyOrder(any(), org.mockito.ArgumentMatchers.eq("pkg-1"),
                org.mockito.ArgumentMatchers.eq(List.of("i-1", "i-2", "i-3")), org.mockito.ArgumentMatchers.eq(621));
        assertThat(response.getPackageStatus()).isEqualTo("Cancelled");
    }

    @Test
    void cancel_withSomeItems_keepsTheOrderOpen() {
        orderWithPayload("GO");

        var response = orderService.cancel(5L, new com.ael.algoryqrservice.qrservice.integration.ubereats.model.dto.UberEatsDtos.CancelOrderRequest(623, List.of("i-3")));

        verify(UberEatsClient).unsupplyOrder(any(), org.mockito.ArgumentMatchers.eq("pkg-1"),
                org.mockito.ArgumentMatchers.eq(List.of("i-3")), org.mockito.ArgumentMatchers.eq(623));
        assertThat(response.getPackageStatus()).isEqualTo("Picking");
    }

    @Test
    void cancel_withOwnCourierReasonOnUberCourierOrder_isRejected() {
        orderWithPayload("GO");

        assertThatThrownBy(() -> orderService.cancel(5L,
                new com.ael.algoryqrservice.qrservice.integration.ubereats.model.dto.UberEatsDtos.CancelOrderRequest(624, null)))
                .isInstanceOf(com.ael.algoryqrservice.qrservice.exception.BadRequestException.class);
        verify(UberEatsClient, never()).unsupplyOrder(any(), anyString(), any(), org.mockito.ArgumentMatchers.anyInt());
    }

    @Test
    void cancel_withTgoSideReason_isRejected() {
        assertThatThrownBy(() -> orderService.cancel(5L,
                new com.ael.algoryqrservice.qrservice.integration.ubereats.model.dto.UberEatsDtos.CancelOrderRequest(661, null)))
                .isInstanceOf(com.ael.algoryqrservice.qrservice.exception.BadRequestException.class);
    }

    @Test
    void markShipped_onUberCourierOrder_isRejected() {
        orderWithPayload("GO");

        assertThatThrownBy(() -> orderService.markShipped(5L))
                .isInstanceOf(com.ael.algoryqrservice.qrservice.exception.BadRequestException.class);
        verify(UberEatsClient, never()).markShipped(any(), anyString());
    }

    @Test
    void markDelivered_onOwnCourierOrder_callsUberEats() {
        orderWithPayload("STORE");

        var response = orderService.markDelivered(5L);

        verify(UberEatsClient).markDelivered(any(), org.mockito.ArgumentMatchers.eq("pkg-1"));
        assertThat(response.getPackageStatus()).isEqualTo("Delivered");
        assertThat(response.getDeliveryModel()).isEqualTo("STORE");
    }

    private UberEatsConnection connection(Long id, String restaurantId) {
        UberEatsConnection connection = new UberEatsConnection();
        connection.setId(id);
        connection.setRestaurantId(restaurantId);
        connection.setSellerId("seller-1");
        return connection;
    }

    private UberEatsOrder savedOrder(Long connectionId, String externalId) {
        return UberEatsOrder.builder()
                .id(1L)
                .connectionId(connectionId)
                .externalOrderId(externalId)
                .build();
    }
}
