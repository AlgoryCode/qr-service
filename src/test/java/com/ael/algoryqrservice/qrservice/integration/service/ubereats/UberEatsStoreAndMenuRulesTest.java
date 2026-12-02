package com.ael.algoryqrservice.qrservice.integration.service.ubereats;

import com.ael.algoryqrservice.qrservice.exception.BadRequestException;
import com.ael.algoryqrservice.qrservice.integration.ubereats.model.dto.UberEatsDtos;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UberEatsStoreAndMenuRulesTest {

    @Test
    void normalizeHours_addsSecondsToShortTimes() {
        List<UberEatsDtos.WorkingHour> hours = UberEatsStoreService.normalizeHours(List.of(
                UberEatsDtos.WorkingHour.builder().dayOfWeek("SATURDAY").openingTime("11:00").closingTime("23:59").build()
        ));

        assertThat(hours).singleElement().satisfies(hour -> {
            assertThat(hour.getOpeningTime()).isEqualTo("11:00:00");
            assertThat(hour.getClosingTime()).isEqualTo("23:59:00");
        });
    }

    @Test
    void normalizeHours_rejectsAnOpeningAfterItsClosing() {
        assertThatThrownBy(() -> UberEatsStoreService.normalizeHours(List.of(
                UberEatsDtos.WorkingHour.builder().dayOfWeek("SATURDAY").openingTime("11:00").closingTime("02:30").build()
        ))).isInstanceOf(BadRequestException.class);
    }

    @Test
    void toBatch_collectsFailureReasons() throws Exception {
        UberEatsDtos.BatchResponse batch = UberEatsMenuCommandService.toBatch("b-1", new ObjectMapper().readTree("""
                {
                  "status": "COMPLETED", "itemCount": 2, "failedItemCount": 1,
                  "items": [
                    { "status": "SUCCESS", "failureReasons": [] },
                    { "status": "FAILED", "failureReasons": [ "Ürün bulunamadı" ] }
                  ]
                }
                """));

        assertThat(batch.getStatus()).isEqualTo("COMPLETED");
        assertThat(batch.getFailedItemCount()).isEqualTo(1);
        assertThat(batch.getFailures()).containsExactly("Ürün bulunamadı");
    }
}
