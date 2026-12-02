package com.ael.algoryqrservice.qrservice.integration.ubereats.mapper;

import com.ael.algoryqrservice.qrservice.integration.ubereats.model.dto.UberEatsDtos;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Shapes taken from the Uber Eats Trendyol Go meal API docs (menu, stores, packages). */
class UberEatsMenuAndStoreMappingTest {

    private final UberEatsPayloadMapper mapper = new UberEatsPayloadMapper();
    private final ObjectMapper objectMapper = new ObjectMapper();

    private static final String MENU = """
            {
              "products": [
                { "id": 1, "name": "Adana Kebap", "sellingPrice": 25, "status": "ACTIVE" },
                { "id": 3, "name": "Turşu", "sellingPrice": 0, "status": "PASSIVE" }
              ],
              "sections": [
                { "id": 4567, "name": "Kebaplar", "position": 1, "status": "ACTIVE",
                  "products": [ { "id": 1, "position": 1 } ] },
                { "id": 4568, "name": "Yanlar", "position": 2, "status": "PASSIVE",
                  "products": [ { "id": 3, "position": 1 } ] }
              ]
            }
            """;

    @Test
    void toSections_readsIdNameStatusAndCount() throws Exception {
        List<UberEatsDtos.SectionResponse> sections = mapper.toSections(objectMapper.readTree(MENU));

        assertThat(sections).extracting(UberEatsDtos.SectionResponse::getId).containsExactly("4567", "4568");
        assertThat(sections.get(0).isActive()).isTrue();
        assertThat(sections.get(1).isActive()).isFalse();
        assertThat(sections.get(0).getProductCount()).isEqualTo(1);
        assertThat(sections.get(1).getPosition()).isEqualTo(2);
    }

    @Test
    void toProducts_tagsEachProductWithItsSection() throws Exception {
        List<UberEatsDtos.ProductResponse> products = mapper.toProducts(objectMapper.readTree(MENU));

        assertThat(products).extracting(UberEatsDtos.ProductResponse::getSectionId).containsExactly("4567", "4568");
        assertThat(products.get(1).isAvailable()).isFalse();
    }

    @Test
    void toStores_readsStatusDeliveryTypeAndHours() throws Exception {
        JsonNode root = objectMapper.readTree("""
                {
                  "restaurants": [
                    { "id": 1, "name": "Restoran", "workingStatus": "OPEN", "deliveryType": "STORE",
                      "averageOrderPreparationTimeInMin": 15, "phoneNumber": "902120000000",
                      "workingHours": [ { "dayOfWeek": "MONDAY", "openingTime": "08:00:00", "closingTime": "12:00:00" } ] }
                  ],
                  "totalPages": 1
                }
                """);

        UberEatsDtos.StoreResponse store = mapper.toStores(root).getFirst();

        assertThat(store.getId()).isEqualTo("1");
        assertThat(store.getWorkingStatus()).isEqualTo("OPEN");
        assertThat(store.getDeliveryType()).isEqualTo("STORE");
        assertThat(store.getAveragePreparationMinutes()).isEqualTo(15);
        assertThat(store.getWorkingHours()).singleElement()
                .satisfies(hour -> assertThat(hour.getClosingTime()).isEqualTo("12:00:00"));
    }

    @Test
    void toOrderItems_keepsOnlyUncancelledPackageItemIds() throws Exception {
        JsonNode pkg = objectMapper.readTree("""
                {
                  "id": "abc", "deliveryType": "STORE", "storePickupSelected": false,
                  "lines": [
                    { "productId": 203695, "name": "Big King Menü", "unitSellingPrice": 145,
                      "items": [
                        { "packageItemId": "1000008723596", "isCancelled": false },
                        { "packageItemId": "1000008723597", "isCancelled": true }
                      ] }
                  ]
                }
                """);

        List<UberEatsDtos.OrderItemResponse> items = mapper.toOrderItems(pkg);

        assertThat(items).singleElement()
                .satisfies(item -> assertThat(item.getPackageItemIds()).containsExactly("1000008723596"));
        assertThat(mapper.deliveryModel(pkg)).isEqualTo("STORE");
        assertThat(mapper.storePickup(pkg)).isFalse();
    }
}
