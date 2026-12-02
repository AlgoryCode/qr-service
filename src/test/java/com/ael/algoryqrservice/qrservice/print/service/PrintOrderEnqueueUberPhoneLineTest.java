package com.ael.algoryqrservice.qrservice.print.service;

import com.ael.algoryqrservice.qrservice.integration.ubereats.mapper.UberEatsPayloadMapper;
import com.ael.algoryqrservice.qrservice.integration.ubereats.model.UberEatsOrder;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PrintOrderEnqueueUberPhoneLineTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final PrintOrderEnqueueService service = new PrintOrderEnqueueService(
            null, null, null, new UberEatsPayloadMapper(), null, objectMapper
    );

    @Test
    void uberOrder_printsDynamicNumberAndCode() throws Exception {
        UberEatsOrder order = UberEatsOrder.builder().customerPhone("0212 555 66 77").build();
        var raw = objectMapper.readTree("""
                { "callCenterPhone": "0212 555 66 77", "address": { "phone": "0212 555 66 77", "pinCode": "12345678" } }
                """);

        assertThat(service.uberEatsPhoneLine(order, raw)).isEqualTo("0212 555 66 77 - Kod: 12345678");
    }

    @Test
    void tgoOrder_withoutCode_printsPhoneOnly() throws Exception {
        UberEatsOrder order = UberEatsOrder.builder().customerPhone("0850 000 00 00").build();
        var raw = objectMapper.readTree("""
                { "address": { "phone": "0850 000 00 00" } }
                """);

        assertThat(service.uberEatsPhoneLine(order, raw)).isEqualTo("0850 000 00 00");
        assertThat(service.uberEatsPhoneLine(order, null)).isEqualTo("0850 000 00 00");
    }
}
