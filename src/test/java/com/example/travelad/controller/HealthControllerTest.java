package com.example.travelad.controller;

import org.junit.jupiter.api.Test;
import org.springframework.boot.availability.ApplicationAvailability;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.http.HttpStatus;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class HealthControllerTest {

    @Test
    void refusesTrafficUntilApplicationIsReadyAndDoesNotCacheEitherResponse() {
        var availability = mock(ApplicationAvailability.class);
        var controller = new HealthController(availability);
        when(availability.getReadinessState()).thenReturn(ReadinessState.REFUSING_TRAFFIC);

        var starting = controller.health();
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, starting.getStatusCode());
        assertEquals(Map.of("status", "DOWN"), starting.getBody());
        assertEquals("no-store", starting.getHeaders().getCacheControl());

        when(availability.getReadinessState()).thenReturn(ReadinessState.ACCEPTING_TRAFFIC);
        var ready = controller.health();
        assertEquals(HttpStatus.OK, ready.getStatusCode());
        assertEquals(Map.of("status", "UP"), ready.getBody());
        assertEquals("no-store", ready.getHeaders().getCacheControl());
    }
}
