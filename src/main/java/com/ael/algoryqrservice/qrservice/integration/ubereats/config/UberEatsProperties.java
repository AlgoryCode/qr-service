package com.ael.algoryqrservice.qrservice.integration.ubereats.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "ubereats")
public class UberEatsProperties {

    private String baseUrl = "https://api.tgoapis.com";
    private String userAgentName = "AlgoryQR";
    private String encryptKey = "";
    private Duration connectTimeout = Duration.ofSeconds(5);
    private Duration readTimeout = Duration.ofSeconds(20);
    private int maxAttempts = 3;
    private boolean pollEnabled = true;
    private int pollLookbackHours = 168;
    private int pollPageSize = 50;
    private String webhookApiKey = "";
    private int defaultPreparationMinutes = 30;
    /** Restaurant-caused cancel reason (621 = Tedarik problemi); 661 is a TGO-side reason integrators must not send. */
    private int defaultCancelReasonId = 621;
    /** Sent as x-executor-user when no signed-in user triggered the call (scheduled sync, webhooks). */
    private String systemExecutor = "system@algoryqr.com";
    private final Paths paths = new Paths();

    @Getter
    @Setter
    public static class Paths {
        private String restaurants = "/integrator/store/meal/suppliers/{sellerId}/stores";
        private String restaurantMenu = "/integrator/product/meal/suppliers/{sellerId}/stores/{restaurantId}/products";
        private String restaurantMenuUpsert = "/integrator/product/meal/suppliers/{sellerId}/stores/{restaurantId}/products";
        private String restaurantMenuUpsertMethod = "POST";
        private String orders = "/integrator/order/meal/suppliers/{sellerId}/packages";
        private String orderAccept = "/integrator/order/meal/suppliers/{sellerId}/packages/picked";
        private String orderReject = "/integrator/order/meal/suppliers/{sellerId}/packages/unsupplied";
        private String orderCancel = "/integrator/order/meal/suppliers/{sellerId}/packages/unsupplied";
        private String orderReady = "/integrator/order/meal/suppliers/{sellerId}/packages/invoiced";
        private String orderShipped = "/integrator/order/meal/suppliers/{sellerId}/packages/{orderId}/manual-shipped";
        private String orderDelivered = "/integrator/order/meal/suppliers/{sellerId}/packages/{orderId}/manual-delivered";
        private String storeStatus = "/integrator/store/meal/suppliers/{sellerId}/stores/{restaurantId}/status";
        private String storeWorkingHours = "/integrator/store/meal/suppliers/{sellerId}/stores/{restaurantId}/working-hours";
        private String storeDeliveryTime = "/integrator/store/meal/suppliers/{sellerId}/stores/{restaurantId}/average-delivery-time";
        private String productStatus = "/integrator/product/meal/suppliers/{sellerId}/stores/{restaurantId}/products/{productId}/status";
        private String sectionStatus = "/integrator/product/meal/suppliers/{sellerId}/stores/{restaurantId}/sections/{sectionId}/status";
        private String productPrice = "/integrator/product/meal/suppliers/{sellerId}/products/price";
        private String batchRequest = "/integrator/product/meal/suppliers/{sellerId}/batch-requests/{batchRequestId}";
    }
}
