package com.ael.algoryqrservice.qrservice.integration.ubereats.mapper;

import com.ael.algoryqrservice.qrservice.integration.ubereats.model.dto.UberEatsDtos;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import com.ael.algoryqrservice.qrservice.product.dto.ProductResponse;

@Component
public class UberEatsPayloadMapper {

    private static final ZoneId ZONE = ZoneId.of("Europe/Istanbul");

    public List<UberEatsDtos.RestaurantResponse> toRestaurants(JsonNode root) {
        List<UberEatsDtos.RestaurantResponse> restaurants = new ArrayList<>();
        for (JsonNode node : listNodes(root, "restaurants", "stores", "content", "data", "items")) {
            String id = firstText(node, "id", "restaurantId", "storeId");
            if (id == null) {
                continue;
            }
            restaurants.add(UberEatsDtos.RestaurantResponse.builder()
                    .id(id)
                    .name(firstText(node, "name", "restaurantName", "storeName"))
                    .address(firstText(node, "address", "addressText", "fullAddress"))
                    .build());
        }
        return restaurants;
    }

    public Map<String, Object> toUpsertBody(UberEatsDtos.CreateProductRequest request) {
        if (request == null) {
            return new LinkedHashMap<>();
        }
        Map<String, Object> body = coreUpsertBody(
                request.getName(),
                request.getDescription(),
                request.getPrice(),
                request.getCurrency(),
                request.getCategoryName(),
                request.getImageUrl(),
                request.getAvailable(),
                null
        );
        appendModifierGroups(body, request.getModifierGroups());
        return body;
    }

    public Map<String, Object> toUpdateBody(String productId, UberEatsDtos.CreateProductRequest request) {
        Map<String, Object> body = toUpsertBody(request);
        if (hasText(productId)) {
            body.put("id", productId.trim());
        }
        body.putIfAbsent("modifierProducts", List.of());
        body.putIfAbsent("extraIngredients", List.of());
        return body;
    }

    public Map<String, Object> toUpsertBody(JsonNode productData) {
        if (productData == null || productData.isNull()) {
            return new LinkedHashMap<>();
        }
        Map<String, Object> body = coreUpsertBody(
                firstText(productData, "name"),
                firstText(productData, "description"),
                firstDecimal(productData, "price"),
                firstText(productData, "currency"),
                firstText(productData, "categoryName", "category", "subcategory"),
                firstText(productData, "imageUrl"),
                firstBoolean(productData, "available"),
                firstText(productData, "externalProductId", "partnerProductId", "id")
        );
        appendModifierGroupsFromNode(body, productData);
        return body;
    }

    public UberEatsDtos.ProductResponse toCreatedProduct(
            JsonNode response,
            UberEatsDtos.CreateProductRequest request
    ) {
        List<UberEatsDtos.ProductResponse> products = toProducts(response);
        List<UberEatsDtos.ModifierGroupRequest> groups = request.getModifierGroups() == null
                ? List.of()
                : request.getModifierGroups();
        if (!products.isEmpty()) {
            UberEatsDtos.ProductResponse created = products.getFirst();
            if (created.getModifierGroups() == null || created.getModifierGroups().isEmpty()) {
                created.setModifierGroups(groups);
            }
            return created;
        }
        String id = firstText(response, "id", "productId");
        return UberEatsDtos.ProductResponse.builder()
                .id(id == null ? "" : id)
                .name(request.getName())
                .description(request.getDescription())
                .categoryName(request.getCategoryName())
                .price(request.getPrice())
                .currency(request.getCurrency() == null ? "TRY" : request.getCurrency())
                .imageUrl(request.getImageUrl())
                .available(request.getAvailable() == null || request.getAvailable())
                .modifierGroups(groups)
                .build();
    }

    public List<UberEatsDtos.ProductResponse> toProducts(JsonNode root) {
        Map<String, JsonNode> catalog = indexCatalogProducts(root);
        List<UberEatsDtos.ProductResponse> products = new ArrayList<>();
        JsonNode categories = firstNode(root, "categories", "sections", "menuCategories");
        if (categories != null && categories.isArray()) {
            for (JsonNode category : categories) {
                String categoryName = firstText(category, "name", "categoryName", "title");
                String sectionId = firstText(category, "id", "sectionId");
                for (JsonNode product : listNodes(category, "products", "items", "meals")) {
                    addProduct(products, enrichFromCatalog(product, catalog), categoryName);
                    tagSection(products, productId(product), sectionId);
                }
            }
        }
        if (products.isEmpty()) {
            for (JsonNode product : catalog.values()) {
                addProduct(
                        products,
                        product,
                        firstText(product, "categoryName", "category", "sectionName")
                );
            }
            return products;
        }
        for (Map.Entry<String, JsonNode> entry : catalog.entrySet()) {
            boolean alreadyListed = false;
            for (UberEatsDtos.ProductResponse existing : products) {
                if (entry.getKey().equals(existing.getId())) {
                    alreadyListed = true;
                    break;
                }
            }
            if (!alreadyListed) {
                addProduct(
                        products,
                        entry.getValue(),
                        firstText(entry.getValue(), "categoryName", "category", "sectionName")
                );
            }
        }
        return products;
    }

    private void tagSection(List<UberEatsDtos.ProductResponse> products, String productId, String sectionId) {
        if (productId == null || sectionId == null) {
            return;
        }
        for (UberEatsDtos.ProductResponse product : products) {
            if (productId.equals(product.getId()) && product.getSectionId() == null) {
                product.setSectionId(sectionId);
            }
        }
    }

    /** Menu sections (categories) as Uber Eats returns them under "sections". */
    public List<UberEatsDtos.SectionResponse> toSections(JsonNode root) {
        List<UberEatsDtos.SectionResponse> sections = new ArrayList<>();
        JsonNode nodes = firstNode(root, "sections", "categories", "menuCategories");
        if (nodes == null || !nodes.isArray()) {
            return sections;
        }
        for (JsonNode section : nodes) {
            String id = firstText(section, "id", "sectionId");
            if (id == null) {
                continue;
            }
            JsonNode position = section.get("position");
            sections.add(UberEatsDtos.SectionResponse.builder()
                    .id(id)
                    .name(firstText(section, "name", "categoryName", "title"))
                    .position(position != null && position.canConvertToInt() ? position.asInt() : null)
                    .active(!"PASSIVE".equalsIgnoreCase(firstText(section, "status")))
                    .productCount(listNodes(section, "products", "items", "meals").size())
                    .build());
        }
        return sections;
    }

    /** A store from GET .../stores ("restaurants" array). */
    public List<UberEatsDtos.StoreResponse> toStores(JsonNode root) {
        List<UberEatsDtos.StoreResponse> stores = new ArrayList<>();
        for (JsonNode node : listNodes(root, "restaurants", "stores", "content")) {
            String id = firstText(node, "id", "restaurantId", "storeId");
            if (id == null) {
                continue;
            }
            List<UberEatsDtos.WorkingHour> hours = new ArrayList<>();
            for (JsonNode hour : listNodes(node, "workingHours")) {
                hours.add(UberEatsDtos.WorkingHour.builder()
                        .dayOfWeek(firstText(hour, "dayOfWeek"))
                        .openingTime(firstText(hour, "openingTime"))
                        .closingTime(firstText(hour, "closingTime"))
                        .build());
            }
            JsonNode prep = node.get("averageOrderPreparationTimeInMin");
            stores.add(UberEatsDtos.StoreResponse.builder()
                    .id(id)
                    .name(firstText(node, "name", "restaurantName", "storeName"))
                    .address(firstText(node, "address"))
                    .workingStatus(firstText(node, "workingStatus", "status"))
                    .deliveryType(firstText(node, "deliveryType"))
                    .averagePreparationMinutes(prep != null && prep.canConvertToInt() ? prep.asInt() : null)
                    .phoneNumber(firstText(node, "phoneNumber", "phone"))
                    .workingHours(hours)
                    .build());
        }
        return stores;
    }

    /** STORE (own courier, Model 1) or GO (Uber Eats courier, Model 2). */
    public String deliveryModel(JsonNode node) {
        String value = firstText(node, "deliveryType", "deliveryModel");
        return value == null ? null : value.trim().toUpperCase(java.util.Locale.ROOT);
    }

    public Boolean storePickup(JsonNode node) {
        return firstBoolean(node, "storePickupSelected");
    }

    private List<String> activePackageItemIds(JsonNode line) {
        List<String> ids = new ArrayList<>();
        for (JsonNode item : listNodes(line, "items")) {
            if (item.path("isCancelled").asBoolean(false)) {
                continue;
            }
            String id = firstText(item, "packageItemId");
            if (id != null) {
                ids.add(id);
            }
        }
        return ids;
    }

    private Map<String, JsonNode> indexCatalogProducts(JsonNode root) {
        Map<String, JsonNode> catalog = new LinkedHashMap<>();
        for (JsonNode product : listNodes(root, "products", "items", "content", "data")) {
            String id = productId(product);
            if (id != null) {
                catalog.put(id, product);
            }
        }
        return catalog;
    }

    private JsonNode enrichFromCatalog(JsonNode product, Map<String, JsonNode> catalog) {
        String id = productId(product);
        if (id == null) {
            return product;
        }
        JsonNode full = catalog.get(id);
        return full == null ? product : full;
    }

    private String productId(JsonNode product) {
        return firstText(
                product,
                "id",
                "productId",
                "itemId",
                "stockId",
                "stock.id",
                "product.id",
                "productContentId"
        );
    }

    private String productName(JsonNode product) {
        return firstText(
                product,
                "name",
                "productName",
                "title",
                "nameDisplay",
                "stockName",
                "stockNameDisplay",
                "productContentName",
                "contentName",
                "product.name",
                "product.title",
                "product.productName",
                "stock.name"
        );
    }

    public List<JsonNode> toOrderNodes(JsonNode root) {
        List<JsonNode> orders = new ArrayList<>();
        if (root == null || root.isNull()) {
            return orders;
        }
        if (isOrderLike(root)) {
            orders.add(root);
            return orders;
        }
        for (JsonNode node : listNodes(root, "orders", "packages", "content", "data", "items")) {
            if (isOrderLike(node) || node.isObject()) {
                orders.add(node);
            }
        }
        return orders;
    }

    public String externalOrderId(JsonNode node) {
        return firstText(node, "id", "orderId", "packageId", "externalOrderId");
    }

    public String orderNumber(JsonNode node) {
        return firstText(node, "orderCode", "orderNumber", "order.code", "shipmentNumber");
    }

    public String deliveryType(JsonNode node) {
        String text = firstText(
                node,
                "deliveryTypeText",
                "deliveryProviderName",
                "courierType",
                "deliveryType",
                "deliveryAddressType",
                "delivery.type"
        );
        return text;
    }

    public String paymentMethod(JsonNode node) {
        String text = firstText(
                node,
                "paymentMethodText",
                "payment.paymentMethodText",
                "paymentTypeText",
                "payment.paymentTypeText",
                "paymentMethodName",
                "payment.paymentMethodName",
                "paymentType",
                "payment.type",
                "paymentMethod"
        );
        if (text != null) {
            return text;
        }
        Boolean cashOnDelivery = firstBoolean(node, "isCod", "payment.isCod", "cashOnDelivery");
        if (Boolean.TRUE.equals(cashOnDelivery)) {
            return "Kapıda ödeme";
        }
        return null;
    }

    public String restaurantId(JsonNode node) {
        return firstText(node, "restaurantId", "storeId", "restaurant.id", "store.id");
    }

    public String sellerId(JsonNode node) {
        return firstText(node, "sellerId", "supplierId", "store.sellerId");
    }

    public String packageStatus(JsonNode node) {
        return firstText(node, "packageStatus", "status", "orderStatus");
    }

    public BigDecimal totalAmount(JsonNode node) {
        return firstDecimal(node, "totalPrice", "totalAmount", "amount", "price");
    }

    public String currency(JsonNode node) {
        String value = firstText(node, "currency", "currencyCode");
        return value == null ? "TRY" : value;
    }

    public String customerName(JsonNode node) {
        String combined = firstText(node, "customerName", "customer.fullName", "customer.name");
        if (combined != null) {
            return combined;
        }
        String first = firstText(node, "customer.firstName", "customer.first_name");
        String last = firstText(node, "customer.lastName", "customer.last_name");
        if (first == null && last == null) {
            return null;
        }
        return ((first == null ? "" : first) + " " + (last == null ? "" : last)).trim();
    }

    public String customerPhone(JsonNode node) {
        return firstText(
                node,
                "customerPhone",
                "phoneNumber",
                "customer.phone",
                "customer.gsm",
                "phone",
                "address.phone"
        );
    }

    /**
     * IVR code the restaurant dials after [callCenterPhone] to reach the customer (Uber Eats transition):
     * 8 digits on Uber orders, the 11-digit orderNumber on TGO orders.
     */
    public String customerPinCode(JsonNode node) {
        return firstText(node, "address.pinCode", "pinCode", "deliveryAddress.pinCode", "shippingAddress.pinCode");
    }

    /** Number to dial for the customer; dynamic per order once a store moves to Uber Eats. */
    public String callCenterPhone(JsonNode node) {
        return firstText(node, "callCenterPhone");
    }

    /** Uber's own order id (UUID); only present on Uber orders. */
    public String uberPackageId(JsonNode node) {
        return firstText(node, "uberPackageId");
    }

    public String deliveryAddress(JsonNode node) {
        String text = firstText(
                node,
                "deliveryAddress",
                "deliveryAddress.address1",
                "deliveryAddress.fullAddress",
                "shippingAddress.address1"
        );
        if (text != null) {
            return text;
        }
        JsonNode address = firstNode(node, "address", "deliveryAddress", "shippingAddress");
        if (address == null || !address.isObject()) {
            return null;
        }
        List<String> parts = new ArrayList<>();
        addIfPresent(parts, firstText(address, "neighborhood"));
        addIfPresent(parts, firstText(address, "address1", "address", "fullAddress", "street"));
        addIfPresent(parts, apartmentPart(address));
        addIfPresent(parts, firstText(address, "district", "city", "province"));
        addIfPresent(parts, firstText(node, "addressDescription"));
        return parts.isEmpty() ? null : String.join(", ", parts);
    }

    public String note(JsonNode node) {
        return firstText(node, "customerNote", "note", "orderNote", "description");
    }

    public LocalDateTime packageCreatedAt(JsonNode node) {
        return firstDateTime(node, "packageCreationDate", "createdDate", "orderDate", "createdAt", "packageCreatedAt");
    }

    public List<UberEatsDtos.OrderItemResponse> toOrderItems(JsonNode node) {
        List<UberEatsDtos.OrderItemResponse> items = new ArrayList<>();
        for (JsonNode line : listNodes(node, "lines", "items", "products", "orderItems")) {
            String detail = lineDetail(line);
            items.add(UberEatsDtos.OrderItemResponse.builder()
                    .productId(firstText(line, "productId", "id", "itemId"))
                    .productName(firstText(line, "productName", "name", "title", "nameDisplay"))
                    .quantity(lineQuantity(line))
                    .unitPrice(firstDecimal(line, "unitSellingPrice", "unitPrice", "price", "salePrice"))
                    .options(detail)
                    .detail(detail)
                    .packageItemIds(activePackageItemIds(line))
                    .build());
        }
        return items;
    }

    private Map<String, Object> coreUpsertBody(
            String name,
            String description,
            BigDecimal price,
            String currency,
            String categoryName,
            String imageUrl,
            Boolean available,
            String externalId
    ) {
        Map<String, Object> body = new LinkedHashMap<>();
        if (hasText(externalId)) {
            body.put("id", externalId.trim());
        }
        if (hasText(name)) {
            body.put("name", name.trim());
        }
        if (hasText(description)) {
            body.put("description", description.trim());
        }
        if (price != null) {
            body.put("price", price);
            body.put("salePrice", price);
        }
        body.put("currency", hasText(currency) ? currency.trim() : "TRY");
        if (hasText(categoryName)) {
            body.put("categoryName", categoryName.trim());
        }
        if (hasText(imageUrl)) {
            body.put("imageUrl", imageUrl.trim());
        }
        body.put("selling", available == null || available);
        body.put("status", available != null && !available ? "PASSIVE" : "ACTIVE");
        return body;
    }

    private void appendModifierGroupsFromNode(Map<String, Object> body, JsonNode productData) {
        appendModifierGroups(body, toModifierGroups(productData));
    }

    private List<UberEatsDtos.ModifierGroupRequest> toModifierGroups(JsonNode product) {
        if (product == null || product.isNull()) {
            return List.of();
        }
        JsonNode groups = firstNode(product, "modifierGroups", "modifierProducts");
        if (groups != null && groups.isArray() && !groups.isEmpty()) {
            return parseGroupArray(groups);
        }
        List<UberEatsDtos.ModifierOptionRequest> extras = parseOptionNodes(firstNode(product, "extraIngredients"));
        if (extras.isEmpty()) {
            return List.of();
        }
        return List.of(UberEatsDtos.ModifierGroupRequest.builder()
                .name("Ekstralar")
                .required(false)
                .minSelect(0)
                .maxSelect(Math.max(1, extras.size()))
                .options(extras)
                .build());
    }

    private List<UberEatsDtos.ModifierGroupRequest> parseGroupArray(JsonNode groups) {
        List<UberEatsDtos.ModifierGroupRequest> parsed = new ArrayList<>();
        for (JsonNode group : groups) {
            String name = firstText(group, "name", "title");
            List<UberEatsDtos.ModifierOptionRequest> options = parseModifierOptions(group);
            if (name == null || options.isEmpty()) {
                continue;
            }
            parsed.add(UberEatsDtos.ModifierGroupRequest.builder()
                    .name(name)
                    .required(Boolean.TRUE.equals(firstBoolean(group, "required")))
                    .minSelect(firstInteger(group, "minSelect"))
                    .maxSelect(firstInteger(group, "maxSelect"))
                    .options(options)
                    .build());
        }
        return parsed;
    }

    private List<UberEatsDtos.ModifierOptionRequest> parseModifierOptions(JsonNode group) {
        return parseOptionNodes(firstNode(group, "options", "modifierOptions"));
    }

    private List<UberEatsDtos.ModifierOptionRequest> parseOptionNodes(JsonNode optionsNode) {
        if (optionsNode == null || !optionsNode.isArray()) {
            return List.of();
        }
        List<UberEatsDtos.ModifierOptionRequest> options = new ArrayList<>();
        for (JsonNode option : optionsNode) {
            String name = firstText(option, "name", "title");
            if (name == null) {
                continue;
            }
            options.add(UberEatsDtos.ModifierOptionRequest.builder()
                    .name(name)
                    .price(firstDecimal(option, "price", "priceDelta"))
                    .build());
        }
        return options;
    }

    private void appendModifierGroups(Map<String, Object> body, List<UberEatsDtos.ModifierGroupRequest> groups) {
        if (groups == null || groups.isEmpty()) {
            return;
        }
        List<Map<String, Object>> modifierProducts = new ArrayList<>();
        List<Map<String, Object>> extraIngredients = new ArrayList<>();
        for (UberEatsDtos.ModifierGroupRequest group : groups) {
            Map<String, Object> mapped = mapModifierGroup(group);
            if (mapped == null) {
                continue;
            }
            modifierProducts.add(mapped);
            if (!group.isRequired()) {
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> options = (List<Map<String, Object>>) mapped.get("modifierOptions");
                extraIngredients.addAll(copyOptionMaps(options));
            }
        }
        if (!modifierProducts.isEmpty()) {
            body.put("modifierProducts", modifierProducts);
        }
        if (!extraIngredients.isEmpty()) {
            body.put("extraIngredients", extraIngredients);
        }
    }

    private Map<String, Object> mapModifierGroup(UberEatsDtos.ModifierGroupRequest group) {
        if (group == null || !hasText(group.getName())) {
            return null;
        }
        List<Map<String, Object>> options = mapModifierOptions(group.getOptions());
        if (options.isEmpty()) {
            return null;
        }
        int minSelect = resolvedMin(group.isRequired(), group.getMinSelect());
        Map<String, Object> mapped = new LinkedHashMap<>();
        mapped.put("name", group.getName().trim());
        mapped.put("required", group.isRequired());
        mapped.put("minSelect", minSelect);
        mapped.put("maxSelect", resolvedMax(minSelect, group.getMaxSelect()));
        mapped.put("modifierOptions", options);
        return mapped;
    }

    private List<Map<String, Object>> mapModifierOptions(List<UberEatsDtos.ModifierOptionRequest> options) {
        if (options == null || options.isEmpty()) {
            return List.of();
        }
        List<Map<String, Object>> mapped = new ArrayList<>();
        for (UberEatsDtos.ModifierOptionRequest option : options) {
            if (option == null || !hasText(option.getName())) {
                continue;
            }
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("name", option.getName().trim());
            body.put("price", option.getPrice() == null ? BigDecimal.ZERO : option.getPrice());
            mapped.add(body);
        }
        return mapped;
    }

    private List<Map<String, Object>> copyOptionMaps(List<Map<String, Object>> options) {
        if (options == null || options.isEmpty()) {
            return List.of();
        }
        List<Map<String, Object>> copies = new ArrayList<>();
        for (Map<String, Object> option : options) {
            copies.add(new LinkedHashMap<>(option));
        }
        return copies;
    }

    private int resolvedMin(boolean required, Integer minSelect) {
        int min = minSelect == null ? 0 : Math.max(0, minSelect);
        return required ? Math.max(1, min) : min;
    }

    private int resolvedMax(int minSelect, Integer maxSelect) {
        int max = maxSelect == null ? Math.max(1, minSelect) : maxSelect;
        return Math.max(minSelect, max);
    }

    private Integer firstInteger(JsonNode root, String... paths) {
        JsonNode node = firstNode(root, paths);
        if (node == null || node.isNull() || !node.isValueNode()) {
            return null;
        }
        try {
            return Integer.parseInt(node.asText());
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private void addProduct(List<UberEatsDtos.ProductResponse> products, JsonNode product, String categoryName) {
        String id = productId(product);
        if (id == null) {
            return;
        }
        for (UberEatsDtos.ProductResponse existing : products) {
            if (id.equals(existing.getId())) {
                return;
            }
        }
        String name = productName(product);
        String description = firstText(
                product,
                "description",
                "detail",
                "productDescription",
                "stockDescription",
                "product.description"
        );
        BigDecimal price = firstDecimal(
                product,
                "price",
                "salePrice",
                "sellingPrice",
                "listPrice",
                "unitPrice",
                "amount",
                "product.price",
                "product.salePrice",
                "stock.salePrice"
        );
        String currency = firstText(product, "currency", "currencyCode", "product.currency");
        products.add(UberEatsDtos.ProductResponse.builder()
                .id(id)
                .name(name)
                .description(description)
                .categoryName(categoryName)
                .price(price)
                .currency(currency == null ? "TRY" : currency)
                .imageUrl(firstText(
                        product,
                        "imageUrl",
                        "image",
                        "photoUrl",
                        "images.0",
                        "images.0.url",
                        "product.images.0",
                        "product.imageUrl"
                ))
                .available(isAvailable(product))
                .modifierGroups(toModifierGroups(product))
                .build());
    }

    private boolean isAvailable(JsonNode product) {
        Boolean selling = firstBoolean(product, "selling", "isSelling", "available", "isAvailable", "active");
        if (selling != null) {
            return selling;
        }
        String status = firstText(product, "status", "sellingStatus");
        if (status == null) {
            return true;
        }
        String normalized = status.toLowerCase(Locale.ROOT);
        return !(normalized.contains("passive")
                || normalized.contains("sold")
                || normalized.contains("unavail")
                || normalized.contains("closed"));
    }

    private int lineQuantity(JsonNode line) {
        JsonNode packageItems = firstNode(line, "items");
        if (packageItems != null && packageItems.isArray() && !packageItems.isEmpty()) {
            return packageItems.size();
        }
        return firstInt(line, "quantity", "qty", "count");
    }

    private String lineDetail(JsonNode line) {
        List<String> parts = new ArrayList<>();
        collectLineOptions(line, parts, 0);
        addIfPresent(parts, firstText(line, "note", "description"));
        return parts.isEmpty() ? null : String.join(" · ", parts);
    }

    private void collectLineOptions(JsonNode line, List<String> parts, int depth) {
        if (line == null || depth > 3) {
            return;
        }
        appendNamedNodes(parts, firstNode(line, "extraIngredients"), null);
        appendNamedNodes(parts, firstNode(line, "removedIngredients"), "Çıkarılan");
        JsonNode modifiers = firstNode(line, "modifierProducts", "modifiers", "options");
        if (modifiers != null && modifiers.isArray()) {
            for (JsonNode modifier : modifiers) {
                String name = modifier.isTextual() ? modifier.asText() : firstText(modifier, "name", "title");
                addIfPresent(parts, name);
                collectLineOptions(modifier, parts, depth + 1);
            }
            return;
        }
        if (modifiers != null && modifiers.isTextual()) {
            addIfPresent(parts, modifiers.asText());
        }
    }

    private void appendNamedNodes(List<String> parts, JsonNode nodes, String suffix) {
        if (nodes == null || nodes.isNull()) {
            return;
        }
        if (nodes.isTextual()) {
            addIfPresent(parts, suffix == null ? nodes.asText() : nodes.asText() + " (" + suffix + ")");
            return;
        }
        if (!nodes.isArray()) {
            return;
        }
        for (JsonNode node : nodes) {
            String name = node.isTextual() ? node.asText() : firstText(node, "name", "title", "optionNameDisplay");
            if (name == null) {
                continue;
            }
            addIfPresent(parts, suffix == null ? name : name + " (" + suffix + ")");
        }
    }

    private String apartmentPart(JsonNode address) {
        List<String> parts = new ArrayList<>();
        addIfPresent(parts, labeledPart("Apt", firstText(address, "apartmentNumber")));
        addIfPresent(parts, labeledPart("Kat", firstText(address, "floor")));
        addIfPresent(parts, labeledPart("Kapı", firstText(address, "doorNumber")));
        addIfPresent(parts, labeledPart("Firma", firstText(address, "company")));
        return parts.isEmpty() ? null : String.join(" ", parts);
    }

    private String labeledPart(String label, String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return label + ": " + value.trim();
    }

    private boolean isOrderLike(JsonNode node) {
        return node != null && node.isObject() && externalOrderId(node) != null;
    }

    private List<JsonNode> listNodes(JsonNode root, String... keys) {
        if (root == null || root.isNull()) {
            return List.of();
        }
        if (root.isArray()) {
            List<JsonNode> nodes = new ArrayList<>();
            root.forEach(nodes::add);
            return nodes;
        }
        for (String key : keys) {
            JsonNode node = firstNode(root, key);
            if (node != null && node.isArray()) {
                List<JsonNode> nodes = new ArrayList<>();
                node.forEach(nodes::add);
                return nodes;
            }
        }
        return List.of();
    }

    private JsonNode firstNode(JsonNode root, String... paths) {
        if (root == null) {
            return null;
        }
        for (String path : paths) {
            JsonNode current = root;
            for (String part : path.split("\\.")) {
                if (current == null) {
                    break;
                }
                if (part.chars().allMatch(Character::isDigit) && current.isArray()) {
                    int index = Integer.parseInt(part);
                    current = index < current.size() ? current.get(index) : null;
                } else {
                    current = current.get(part);
                }
            }
            if (current != null && !current.isNull()) {
                return current;
            }
        }
        return null;
    }

    private String firstText(JsonNode root, String... paths) {
        JsonNode node = firstNode(root, paths);
        if (node == null || node.isNull() || node.isMissingNode()) {
            return null;
        }
        String value = node.isValueNode() ? node.asText() : null;
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    private BigDecimal firstDecimal(JsonNode root, String... paths) {
        JsonNode node = firstNode(root, paths);
        if (node == null || node.isNull() || !node.isValueNode()) {
            return null;
        }
        try {
            return new BigDecimal(node.asText());
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private int firstInt(JsonNode root, String... paths) {
        JsonNode node = firstNode(root, paths);
        if (node == null || node.isNull() || !node.isValueNode()) {
            return 1;
        }
        try {
            return Math.max(1, Integer.parseInt(node.asText()));
        } catch (NumberFormatException exception) {
            return 1;
        }
    }

    private Boolean firstBoolean(JsonNode root, String... paths) {
        JsonNode node = firstNode(root, paths);
        if (node == null || node.isNull() || !node.isValueNode()) {
            return null;
        }
        if (node.isBoolean()) {
            return node.asBoolean();
        }
        String value = node.asText();
        if (value == null || value.isBlank()) {
            return null;
        }
        return Boolean.parseBoolean(value) || "1".equals(value);
    }

    private LocalDateTime firstDateTime(JsonNode root, String... paths) {
        JsonNode node = firstNode(root, paths);
        if (node == null || node.isNull()) {
            return null;
        }
        if (node.isNumber()) {
            long epoch = node.asLong();
            if (epoch > 1_000_000_000_000L) {
                return LocalDateTime.ofInstant(Instant.ofEpochMilli(epoch), ZONE);
            }
            if (epoch > 1_000_000_000L) {
                return LocalDateTime.ofInstant(Instant.ofEpochSecond(epoch), ZONE);
            }
        }
        String text = node.asText();
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return LocalDateTime.ofInstant(Instant.parse(text), ZONE);
        } catch (DateTimeParseException ignored) {
            try {
                return LocalDateTime.parse(text);
            } catch (DateTimeParseException exception) {
                return null;
            }
        }
    }

    private void addIfPresent(List<String> parts, String value) {
        if (value != null && !value.isBlank()) {
            parts.add(value.trim());
        }
    }
}
