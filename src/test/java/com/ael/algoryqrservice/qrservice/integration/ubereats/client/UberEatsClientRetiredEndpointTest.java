package com.ael.algoryqrservice.qrservice.integration.ubereats.client;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class UberEatsClientRetiredEndpointTest {

    @Test
    void plainText404_isRetiredEndpoint() {
        assertThat(UberEatsClient.isRetiredEndpoint(404, "404 page not found")).isTrue();
        assertThat(UberEatsClient.isRetiredEndpoint(404, "404 page not found\n")).isTrue();
    }

    @Test
    void json404_isNotRetiredEndpoint() {
        assertThat(UberEatsClient.isRetiredEndpoint(404, "{\"status\":404,\"message\":\"package.not.found\"}")).isFalse();
        assertThat(UberEatsClient.isRetiredEndpoint(404, null)).isFalse();
    }

    @Test
    void notAvailable403_isRetiredEndpoint_butAuth403IsNot() {
        assertThat(UberEatsClient.isRetiredEndpoint(403, "{\"message\":\"endpoint.not-available.error\"}")).isTrue();
        assertThat(UberEatsClient.isRetiredEndpoint(403, "{\"exception\":\"ClientApiAuthenticationException\"}")).isFalse();
        assertThat(UberEatsClient.isRetiredEndpoint(401, "endpoint.not-available.error")).isFalse();
    }
}
