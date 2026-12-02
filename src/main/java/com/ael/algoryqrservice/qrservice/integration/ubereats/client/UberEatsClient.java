package com.ael.algoryqrservice.qrservice.integration.ubereats.client;

import com.ael.algoryqrservice.qrservice.integration.ubereats.config.UberEatsProperties;
import com.ael.algoryqrservice.qrservice.integration.ubereats.model.dto.UberEatsDtos;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
@Slf4j
public class UberEatsClient {

    private final RestClient restClient;
    private final UberEatsProperties properties;
    private final ObjectMapper objectMapper;

    public UberEatsClient(
            @Qualifier("uberEatsRestClient") RestClient restClient,
            UberEatsProperties properties,
            ObjectMapper objectMapper
    ) {
        this.restClient = restClient;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    public JsonNode listRestaurants(UberEatsDtos.Credentials credentials) {
        return exchange(HttpMethod.GET, expand(properties.getPaths().getRestaurants(), credentials, null), credentials, null);
    }

    public JsonNode getMenu(UberEatsDtos.Credentials credentials) {
        requireRestaurant(credentials);
        return exchange(HttpMethod.GET, expand(properties.getPaths().getRestaurantMenu(), credentials, null), credentials, null);
    }

    public JsonNode upsertMenuProduct(UberEatsDtos.Credentials credentials, Object body) {
        requireRestaurant(credentials);
        String path = expand(properties.getPaths().getRestaurantMenuUpsert(), credentials, null);
        return exchange(upsertMethod(), path, credentials, body);
    }

    private HttpMethod upsertMethod() {
        String configured = properties.getPaths().getRestaurantMenuUpsertMethod();
        if (configured == null || configured.isBlank()) {
            return HttpMethod.POST;
        }
        return HttpMethod.valueOf(configured.trim().toUpperCase());
    }

    public JsonNode listOrders(UberEatsDtos.Credentials credentials, Instant start, Instant end) {
        return listOrdersPage(credentials, start, end, 0, properties.getPollPageSize());
    }

    public List<JsonNode> listAllOrders(UberEatsDtos.Credentials credentials, Instant start, Instant end) {
        int pageSize = Math.max(1, Math.min(properties.getPollPageSize(), 200));
        List<JsonNode> orders = new ArrayList<>();
        int page = 0;
        int totalPages = 1;
        while (page < totalPages) {
            JsonNode payload = listOrdersPage(credentials, start, end, page, pageSize);
            List<JsonNode> nodes = new ArrayList<>();
            for (JsonNode node : extractOrderNodes(payload)) {
                nodes.add(node);
            }
            orders.addAll(nodes);
            totalPages = Math.max(1, readTotalPages(payload, nodes.isEmpty()));
            page++;
            if (nodes.isEmpty()) {
                break;
            }
        }
        return orders;
    }

    private JsonNode listOrdersPage(
            UberEatsDtos.Credentials credentials,
            Instant start,
            Instant end,
            int page,
            int size
    ) {
        String path = expand(properties.getPaths().getOrders(), credentials, null);
        UriComponentsBuilder builder = UriComponentsBuilder.fromPath(path)
                .queryParam("packageModificationStartDate", start.toEpochMilli())
                .queryParam("packageModificationEndDate", end.toEpochMilli())
                .queryParam("startDate", start.toEpochMilli())
                .queryParam("endDate", end.toEpochMilli())
                .queryParam("page", Math.max(0, page))
                .queryParam("size", Math.max(1, size));
        if (credentials.getRestaurantId() != null && !credentials.getRestaurantId().isBlank()) {
            builder.queryParam("restaurantId", credentials.getRestaurantId());
            builder.queryParam("storeId", credentials.getRestaurantId());
        }
        return exchange(HttpMethod.GET, builder.build(true).toUriString(), credentials, null);
    }

    private Iterable<JsonNode> extractOrderNodes(JsonNode payload) {
        List<JsonNode> nodes = new ArrayList<>();
        if (payload == null || payload.isNull()) {
            return nodes;
        }
        if (payload.isArray()) {
            payload.forEach(nodes::add);
            return nodes;
        }
        JsonNode content = payload.get("content");
        if (content != null && content.isArray()) {
            content.forEach(nodes::add);
            return nodes;
        }
        JsonNode packages = payload.get("packages");
        if (packages != null && packages.isArray()) {
            packages.forEach(nodes::add);
            return nodes;
        }
        if (payload.has("id")) {
            nodes.add(payload);
        }
        return nodes;
    }

    private int readTotalPages(JsonNode payload, boolean emptyPage) {
        if (payload == null || payload.isNull()) {
            return emptyPage ? 0 : 1;
        }
        if (payload.has("totalPages")) {
            return Math.max(0, payload.get("totalPages").asInt(0));
        }
        if (payload.has("pageCount")) {
            return Math.max(0, payload.get("pageCount").asInt(0));
        }
        return emptyPage ? 0 : 1;
    }

    /** PUT packages/picked: the restaurant accepts the package and says how long it will take. */
    public void acceptOrder(UberEatsDtos.Credentials credentials, String packageId, int preparationMinutes) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("packageId", packageId);
        body.put("preparationTime", preparationMinutes);
        exchange(HttpMethod.PUT, expand(properties.getPaths().getOrderAccept(), credentials, null), credentials, body);
    }

    /**
     * PUT packages/unsupplied: restaurant-side cancel. Every packageItemId cancels the whole package; a subset
     * cancels only those items.
     */
    public void unsupplyOrder(
            UberEatsDtos.Credentials credentials,
            String packageId,
            List<String> packageItemIds,
            int reasonId
    ) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("packageId", packageId);
        body.put("itemIdList", packageItemIds);
        body.put("reasonId", reasonId);
        exchange(HttpMethod.PUT, expand(properties.getPaths().getOrderCancel(), credentials, null), credentials, body);
    }

    /** PUT packages/invoiced: preparation finished. Uber may already have done this on its own; repeating is fine. */
    public void markReady(UberEatsDtos.Credentials credentials, String packageId) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("packageId", packageId);
        exchange(HttpMethod.PUT, expand(properties.getPaths().getOrderReady(), credentials, null), credentials, body);
    }

    /** Restaurant's own courier left with the package (Model 1 only). */
    public void markShipped(UberEatsDtos.Credentials credentials, String packageId) {
        exchange(HttpMethod.PUT, expand(properties.getPaths().getOrderShipped(), credentials, packageId), credentials, Map.of());
    }

    /** Restaurant's own courier delivered the package (Model 1 only). */
    public void markDelivered(UberEatsDtos.Credentials credentials, String packageId) {
        exchange(HttpMethod.PUT, expand(properties.getPaths().getOrderDelivered(), credentials, packageId), credentials, Map.of());
    }

    /** OPEN or CLOSED for the connected store. */
    public void updateStoreStatus(UberEatsDtos.Credentials credentials, String status) {
        requireRestaurant(credentials);
        exchange(HttpMethod.PUT, expand(properties.getPaths().getStoreStatus(), credentials, null), credentials,
                Map.of("status", status));
    }

    public void updateWorkingHours(UberEatsDtos.Credentials credentials, List<UberEatsDtos.WorkingHour> hours) {
        requireRestaurant(credentials);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (UberEatsDtos.WorkingHour hour : hours) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("dayOfWeek", hour.getDayOfWeek());
            row.put("openingTime", hour.getOpeningTime());
            row.put("closingTime", hour.getClosingTime());
            rows.add(row);
        }
        exchange(HttpMethod.PUT, expand(properties.getPaths().getStoreWorkingHours(), credentials, null), credentials,
                Map.of("workingHours", rows));
    }

    /** Own-courier stores only; min 15-85, max 20-90, both multiples of 5. */
    public void updateDeliveryTime(UberEatsDtos.Credentials credentials, int min, int max) {
        requireRestaurant(credentials);
        exchange(HttpMethod.PUT, expand(properties.getPaths().getStoreDeliveryTime(), credentials, null), credentials,
                Map.of("min", min, "max", max));
    }

    /** ACTIVE or PASSIVE: puts a product on or off sale. */
    public void updateProductStatus(UberEatsDtos.Credentials credentials, String productId, String status) {
        requireRestaurant(credentials);
        String path = expand(properties.getPaths().getProductStatus(), credentials, null)
                .replace("{productId}", productId);
        exchange(HttpMethod.PUT, path, credentials, Map.of("status", status));
    }

    /** ACTIVE or PASSIVE: puts a whole menu section (category) on or off sale. */
    public void updateSectionStatus(UberEatsDtos.Credentials credentials, String sectionId, String status) {
        requireRestaurant(credentials);
        String path = expand(properties.getPaths().getSectionStatus(), credentials, null)
                .replace("{sectionId}", sectionId);
        exchange(HttpMethod.PUT, path, credentials, Map.of("status", status));
    }

    /** Queues price changes for the connected store and returns the batchRequestId to poll. */
    public String updatePrices(UberEatsDtos.Credentials credentials, List<UberEatsDtos.PriceChange> changes) {
        requireRestaurant(credentials);
        List<Map<String, Object>> items = new ArrayList<>();
        for (UberEatsDtos.PriceChange change : changes) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("restaurantId", parseLongOrText(credentials.getRestaurantId()));
            item.put("productId", parseLongOrText(change.getProductId()));
            item.put("sellingPrice", change.getPrice());
            items.add(item);
        }
        JsonNode response = exchange(HttpMethod.POST, expand(properties.getPaths().getProductPrice(), credentials, null),
                credentials, Map.of("items", items));
        return response == null || response.isNull() ? null : response.path("batchRequestId").asText(null);
    }

    public JsonNode getBatchRequest(UberEatsDtos.Credentials credentials, String batchRequestId) {
        String path = expand(properties.getPaths().getBatchRequest(), credentials, null)
                .replace("{batchRequestId}", batchRequestId);
        return exchange(HttpMethod.GET, path, credentials, null);
    }

    private Object parseLongOrText(String value) {
        try {
            return Long.parseLong(value.trim());
        } catch (RuntimeException exception) {
            return value;
        }
    }

    private JsonNode exchange(HttpMethod method, String path, UberEatsDtos.Credentials credentials, Object body) {
        int attempts = Math.max(1, properties.getMaxAttempts());
        RestClientResponseException lastResponse = null;
        Exception lastError = null;
        for (int attempt = 1; attempt <= attempts; attempt++) {
            try {
                RestClient.RequestBodySpec spec = restClient.method(method)
                        .uri(path)
                        .headers(headers -> applyAuth(headers, credentials))
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON);
                if (body != null) {
                    spec.body(body);
                }
                String raw = spec.retrieve().body(String.class);
                if (raw == null || raw.isBlank()) {
                    return objectMapper.nullNode();
                }
                return objectMapper.readTree(raw);
            } catch (RestClientResponseException exception) {
                lastResponse = exception;
                if (!retryable(exception.getStatusCode().value()) || attempt == attempts) {
                    throw wrap(exception);
                }
            } catch (UberEatsClientException exception) {
                throw exception;
            } catch (Exception exception) {
                lastError = exception;
                if (attempt == attempts) {
                    throw new UberEatsClientException("Uber Eats yanıt vermedi", exception);
                }
            }
        }
        if (lastResponse != null) {
            throw wrap(lastResponse);
        }
        throw new UberEatsClientException("Uber Eats yanıt vermedi", lastError);
    }

    private void applyAuth(HttpHeaders headers, UberEatsDtos.Credentials credentials) {
        headers.set(HttpHeaders.AUTHORIZATION, authorization(credentials));
        headers.set(HttpHeaders.USER_AGENT, userAgent(credentials));
        // Required on order endpoints: who integrates, and who pressed the button.
        headers.set("x-agentname", properties.getUserAgentName());
        String executor = credentials.getExecutorEmail();
        headers.set("x-executor-user", executor == null || executor.isBlank() ? properties.getSystemExecutor() : executor);
    }

    static final String NOT_AVAILABLE_MESSAGE = "Bu işlem Uber Eats'e geçen restoranlarda artık desteklenmiyor";

    private UberEatsClientException wrap(RestClientResponseException exception) {
        int status = exception.getStatusCode().value();
        if (isRetiredEndpoint(status, exception.getResponseBodyAsString())) {
            log.info("Uber Eats endpoint not available for this store (HTTP {})", status);
            return new UberEatsClientException(NOT_AVAILABLE_MESSAGE, exception, status);
        }
        if (status == 401 || status == 403) {
            return new UberEatsClientException("Uber Eats kimlik bilgileri reddedildi", exception, status);
        }
        log.warn("Uber Eats HTTP {} {}", status, exception.getResponseBodyAsString());
        return new UberEatsClientException("Uber Eats isteği başarısız oldu (HTTP " + status + ")", exception, status);
    }

    /**
     * Endpoints retired for stores that moved to Uber Eats answer 404 with a plain-text "404 page not found"
     * body (not JSON), and review endpoints answer 403 "endpoint.not-available.error". Neither is a credential
     * problem.
     */
    static boolean isRetiredEndpoint(int status, String body) {
        String text = body == null ? "" : body.trim().toLowerCase(java.util.Locale.ROOT);
        if (status == 404) {
            return text.startsWith("404 page not found");
        }
        return status == 403 && text.contains("endpoint.not-available");
    }

    private boolean retryable(int status) {
        return status == 408 || status == 429 || status >= 500;
    }

    private String expand(String template, UberEatsDtos.Credentials credentials, String orderId) {
        if (template == null || template.isBlank()) {
            throw new UberEatsClientException("Uber Eats yol şablonu tanımsız");
        }
        String path = template
                .replace("{sellerId}", nullToEmpty(credentials.getSellerId()))
                .replace("{supplierId}", nullToEmpty(credentials.getSellerId()))
                .replace("{restaurantId}", nullToEmpty(credentials.getRestaurantId()))
                .replace("{storeId}", nullToEmpty(credentials.getRestaurantId()))
                .replace("{orderId}", nullToEmpty(orderId));
        if (path.contains("{")) {
            throw new UberEatsClientException("Uber Eats yolunda eksik parametre var");
        }
        return path;
    }

    private String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private void requireRestaurant(UberEatsDtos.Credentials credentials) {
        if (credentials.getRestaurantId() == null || credentials.getRestaurantId().isBlank()) {
            throw new UberEatsClientException("Restoran seçilmedi");
        }
    }

    private String authorization(UberEatsDtos.Credentials credentials) {
        String raw = credentials.getApiKey() + ":" + credentials.getApiSecret();
        return "Basic " + Base64.getEncoder().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    private String userAgent(UberEatsDtos.Credentials credentials) {
        return credentials.getSellerId() + " - " + properties.getUserAgentName();
    }
}
