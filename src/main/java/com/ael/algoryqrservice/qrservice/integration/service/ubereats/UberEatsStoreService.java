package com.ael.algoryqrservice.qrservice.integration.service.ubereats;

import com.ael.algoryqrservice.qrservice.exception.BadRequestException;
import com.ael.algoryqrservice.qrservice.exception.NotFoundException;
import com.ael.algoryqrservice.qrservice.integration.ubereats.client.UberEatsClient;
import com.ael.algoryqrservice.qrservice.integration.ubereats.mapper.UberEatsPayloadMapper;
import com.ael.algoryqrservice.qrservice.integration.ubereats.model.UberEatsConnection;
import com.ael.algoryqrservice.qrservice.integration.ubereats.model.dto.UberEatsDtos;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/** The connected restaurant's own settings on Uber Eats: open/closed, opening hours, delivery time. */
@Service
@RequiredArgsConstructor
public class UberEatsStoreService {

    private final UberEatsConnectionService connectionService;
    private final UberEatsClient uberEatsClient;
    private final UberEatsPayloadMapper payloadMapper;

    public UberEatsDtos.StoreResponse getStore(Long branchId) {
        return loadStore(connectionService.requireConnected(branchId));
    }

    public UberEatsDtos.StoreResponse setOpen(Long branchId, boolean open) {
        UberEatsConnection connection = connectionService.requireConnected(branchId);
        String status = open ? "OPEN" : "CLOSED";
        uberEatsClient.updateStoreStatus(connectionService.decrypt(connection), status);
        UberEatsDtos.StoreResponse store = loadStore(connection);
        // Uber Eats can take a moment to reflect the change on GET; show what was just set.
        store.setWorkingStatus(status);
        return store;
    }

    public UberEatsDtos.StoreResponse setWorkingHours(Long branchId, List<UberEatsDtos.WorkingHour> hours) {
        UberEatsConnection connection = connectionService.requireConnected(branchId);
        List<UberEatsDtos.WorkingHour> normalized = normalizeHours(hours);
        uberEatsClient.updateWorkingHours(connectionService.decrypt(connection), normalized);
        UberEatsDtos.StoreResponse store = loadStore(connection);
        store.setWorkingHours(normalized);
        return store;
    }

    public UberEatsDtos.StoreResponse setDeliveryTime(Long branchId, int min, int max) {
        if (min % 5 != 0 || max % 5 != 0) {
            throw new BadRequestException("Teslimat süreleri 5'in katı olmalı");
        }
        if (min >= max) {
            throw new BadRequestException("En kısa süre en uzun süreden küçük olmalı");
        }
        UberEatsConnection connection = connectionService.requireConnected(branchId);
        UberEatsDtos.StoreResponse store = loadStore(connection);
        if (!"STORE".equalsIgnoreCase(store.getDeliveryType())) {
            throw new BadRequestException("Teslimat süresi yalnızca kendi kuryesiyle teslim eden restoranlarda değiştirilebilir");
        }
        uberEatsClient.updateDeliveryTime(connectionService.decrypt(connection), min, max);
        return store;
    }

    private UberEatsDtos.StoreResponse loadStore(UberEatsConnection connection) {
        String restaurantId = connection.getRestaurantId();
        return payloadMapper.toStores(uberEatsClient.listRestaurants(connectionService.decrypt(connection))).stream()
                .filter(store -> store.getId().equals(restaurantId))
                .findFirst()
                .orElseThrow(() -> new NotFoundException("Bağlı restoran Uber Eats'te bulunamadı"));
    }

    /** "HH:mm" becomes "HH:mm:00"; an opening time must be before its closing time on the same day. */
    static List<UberEatsDtos.WorkingHour> normalizeHours(List<UberEatsDtos.WorkingHour> hours) {
        List<UberEatsDtos.WorkingHour> normalized = new ArrayList<>();
        for (UberEatsDtos.WorkingHour hour : hours == null ? List.<UberEatsDtos.WorkingHour>of() : hours) {
            String opening = withSeconds(hour.getOpeningTime());
            String closing = withSeconds(hour.getClosingTime());
            if (opening.compareTo(closing) >= 0) {
                throw new BadRequestException("Açılış saati kapanış saatinden önce olmalı; gece yarısını geçen saatleri ertesi güne ayrı satır olarak girin");
            }
            normalized.add(UberEatsDtos.WorkingHour.builder()
                    .dayOfWeek(hour.getDayOfWeek())
                    .openingTime(opening)
                    .closingTime(closing)
                    .build());
        }
        return normalized;
    }

    private static String withSeconds(String time) {
        String trimmed = time == null ? "" : time.trim();
        return trimmed.length() == 5 ? trimmed + ":00" : trimmed;
    }
}
