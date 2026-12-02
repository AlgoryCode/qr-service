package com.ael.algoryqrservice.qrservice.integration.service.ubereats;

import com.ael.algoryqrservice.qrservice.exception.BadRequestException;
import com.ael.algoryqrservice.qrservice.integration.ubereats.client.UberEatsClient;
import com.ael.algoryqrservice.qrservice.integration.ubereats.mapper.UberEatsPayloadMapper;
import com.ael.algoryqrservice.qrservice.integration.ubereats.model.UberEatsConnection;
import com.ael.algoryqrservice.qrservice.integration.ubereats.model.dto.UberEatsDtos;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * What the Uber Eats meal API lets an integrator change on the menu: product and section sale status, and prices.
 * Creating, renaming or deleting products and sections is not offered by the API.
 */
@Service
@RequiredArgsConstructor
public class UberEatsMenuCommandService {

    private final UberEatsConnectionService connectionService;
    private final UberEatsClient uberEatsClient;
    private final UberEatsPayloadMapper payloadMapper;

    public List<UberEatsDtos.SectionResponse> listSections(Long branchId) {
        UberEatsConnection connection = connectionService.requireConnected(branchId);
        return payloadMapper.toSections(uberEatsClient.getMenu(connectionService.decrypt(connection)));
    }

    public void setProductActive(Long branchId, String productId, boolean active) {
        UberEatsConnection connection = connectionService.requireConnected(branchId);
        uberEatsClient.updateProductStatus(connectionService.decrypt(connection), productId, active ? "ACTIVE" : "PASSIVE");
    }

    public void setSectionActive(Long branchId, String sectionId, boolean active) {
        UberEatsConnection connection = connectionService.requireConnected(branchId);
        uberEatsClient.updateSectionStatus(connectionService.decrypt(connection), sectionId, active ? "ACTIVE" : "PASSIVE");
    }

    public UberEatsDtos.BatchResponse updatePrices(Long branchId, List<UberEatsDtos.PriceChange> changes) {
        if (changes == null || changes.isEmpty()) {
            throw new BadRequestException("Güncellenecek fiyat yok");
        }
        UberEatsConnection connection = connectionService.requireConnected(branchId);
        String batchRequestId = uberEatsClient.updatePrices(connectionService.decrypt(connection), changes);
        return UberEatsDtos.BatchResponse.builder()
                .batchRequestId(batchRequestId)
                .itemCount(changes.size())
                .build();
    }

    public UberEatsDtos.BatchResponse getBatch(Long branchId, String batchRequestId) {
        UberEatsConnection connection = connectionService.requireConnected(branchId);
        return toBatch(batchRequestId, uberEatsClient.getBatchRequest(connectionService.decrypt(connection), batchRequestId));
    }

    static UberEatsDtos.BatchResponse toBatch(String batchRequestId, JsonNode node) {
        List<String> failures = new ArrayList<>();
        if (node != null) {
            for (JsonNode item : node.path("items")) {
                for (JsonNode reason : item.path("failureReasons")) {
                    String text = reason.isTextual() ? reason.asText() : reason.path("message").asText(reason.toString());
                    if (!text.isBlank()) {
                        failures.add(text);
                    }
                }
            }
        }
        return UberEatsDtos.BatchResponse.builder()
                .batchRequestId(batchRequestId)
                .status(node == null ? null : node.path("status").asText(null))
                .itemCount(node == null ? 0 : node.path("itemCount").asInt(0))
                .failedItemCount(node == null ? 0 : node.path("failedItemCount").asInt(0))
                .failures(failures)
                .build();
    }
}
