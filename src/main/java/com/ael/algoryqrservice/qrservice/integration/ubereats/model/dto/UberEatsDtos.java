package com.ael.algoryqrservice.qrservice.integration.ubereats.model.dto;

import com.ael.algoryqrservice.qrservice.integration.ubereats.model.UberEatsConnectionStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import com.ael.algoryqrservice.qrservice.product.dto.ProductResponse;

public final class UberEatsDtos {

    private UberEatsDtos() {
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class UpsertConnectionRequest {
        @NotBlank
        private String sellerId;

        private String apiKey;
        private String apiSecret;
        private String restaurantId;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class BranchRequest {
        /** Boş gönderilirse bağlantı tüm şubelerin mutfağında görünür. */
        private Long branchId;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ConnectionResponse {
        private Long id;
        private String sellerId;
        private String apiKeyMasked;
        private String restaurantId;
        private String restaurantName;
        private Long branchId;
        private UberEatsConnectionStatus status;
        private String lastError;
        private LocalDateTime lastSyncedAt;
        private LocalDateTime updatedAt;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class RestaurantResponse {
        private String id;
        private String name;
        private String address;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ProductResponse {
        private String id;
        private String name;
        private String description;
        private String categoryName;
        private BigDecimal price;
        private String currency;
        private String imageUrl;
        private boolean available;
        /** Uber Eats section (category) id; needed to open or close the section. */
        private String sectionId;
        @Builder.Default
        private List<ModifierGroupRequest> modifierGroups = new ArrayList<>();
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ProductPageResponse {
        private List<ProductResponse> content;
        private int page;
        private int size;
        private long totalElements;
        private int totalPages;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class OrderItemResponse {
        private String productId;
        private String productName;
        private int quantity;
        private BigDecimal unitPrice;
        private String options;
        private String detail;
        /** One id per unit still on the order; sent back to cancel some or all of them. */
        @Builder.Default
        private List<String> packageItemIds = new ArrayList<>();
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class OrderResponse {
        private Long id;
        private String externalOrderId;
        private String orderNumber;
        private String deliveryType;
        /** STORE = restaurant's own courier (Model 1), GO = Uber Eats courier (Model 2). */
        private String deliveryModel;
        /** Customer collects at the restaurant. */
        private Boolean storePickup;
        private String paymentMethod;
        private String packageStatus;
        private BigDecimal totalAmount;
        private String currency;
        private String customerName;
        private String customerPhone;
        /** Number to dial for the customer (dynamic on Uber orders). */
        private String callCenterPhone;
        /** IVR code to key in after dialling [callCenterPhone]. */
        private String customerPinCode;
        /** Uber's order id; null on TGO orders. */
        private String uberPackageId;
        private String deliveryAddress;
        private String note;
        private LocalDateTime packageCreatedAt;
        private LocalDateTime updatedAt;
        @Builder.Default
        private List<OrderItemResponse> items = new ArrayList<>();
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class OrderPageResponse {
        private List<OrderResponse> content;
        private int page;
        private int size;
        private long totalElements;
        private int totalPages;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SyncOrdersResponse {
        private int upserted;
        private int lookbackHours;
        private LocalDate from;
        private LocalDate to;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Credentials {
        private String sellerId;
        private String apiKey;
        private String apiSecret;
        private String restaurantId;
        /** Email of the signed-in user, sent as x-executor-user. */
        private String executorEmail;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CreateProductRequest {
        @NotBlank
        private String name;
        private String description;
        private BigDecimal price;
        private String currency;
        @NotBlank
        private String categoryName;
        private String imageUrl;
        private Boolean available;
        @Valid
        @Builder.Default
        private List<ModifierGroupRequest> modifierGroups = new ArrayList<>();
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ModifierGroupRequest {
        @NotBlank
        private String name;
        private boolean required;
        private Integer minSelect;
        private Integer maxSelect;
        @Valid
        @Builder.Default
        private List<ModifierOptionRequest> options = new ArrayList<>();
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ModifierOptionRequest {
        @NotBlank
        private String name;
        private BigDecimal price;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class AcceptOrderRequest {
        @Min(1)
        @Max(180)
        private Integer preparationMinutes;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CancelOrderRequest {
        /** Restaurant-side reason: 621-624, 626, 627. */
        @NotNull
        private Integer reasonId;
        /** Empty cancels the whole package. */
        private List<String> packageItemIds;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class WorkingHour {
        @NotBlank
        @Pattern(regexp = "MONDAY|TUESDAY|WEDNESDAY|THURSDAY|FRIDAY|SATURDAY|SUNDAY")
        private String dayOfWeek;
        @NotBlank
        @Pattern(regexp = "\\d{2}:\\d{2}(:\\d{2})?")
        private String openingTime;
        @NotBlank
        @Pattern(regexp = "\\d{2}:\\d{2}(:\\d{2})?")
        private String closingTime;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class StoreResponse {
        private String id;
        private String name;
        private String address;
        /** OPEN or CLOSED. */
        private String workingStatus;
        /** STORE = own courier (Model 1), GO = Uber Eats courier (Model 2). */
        private String deliveryType;
        private Integer averagePreparationMinutes;
        private String phoneNumber;
        @Builder.Default
        private List<WorkingHour> workingHours = new ArrayList<>();
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class StoreStatusRequest {
        @NotNull
        private Boolean open;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class WorkingHoursRequest {
        @NotNull
        @Valid
        private List<WorkingHour> workingHours;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class DeliveryTimeRequest {
        @NotNull
        @Min(15)
        @Max(85)
        private Integer min;
        @NotNull
        @Min(20)
        @Max(90)
        private Integer max;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SectionResponse {
        private String id;
        private String name;
        private Integer position;
        private boolean active;
        private int productCount;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SaleStatusRequest {
        @NotNull
        private Boolean active;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class PriceChange {
        @NotBlank
        private String productId;
        @NotNull
        @DecimalMin("0.0")
        private BigDecimal price;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class PriceUpdateRequest {
        @NotEmpty
        @Size(max = 1000)
        @Valid
        private List<PriceChange> items;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class BatchResponse {
        private String batchRequestId;
        /** Uber Eats batch status, e.g. COMPLETED; null until it has been looked up. */
        private String status;
        private int itemCount;
        private int failedItemCount;
        @Builder.Default
        private List<String> failures = new ArrayList<>();
    }
}
