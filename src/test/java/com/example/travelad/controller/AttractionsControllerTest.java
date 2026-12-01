package com.example.travelad.controller;

import com.example.travelad.service.AttractionsService;
import com.example.travelad.service.GeoapifyQuota;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AttractionsControllerTest {
    @Test
    void exhaustedBudgetReturnsServiceUnavailableRatherThanAnEmptySuccess() throws Exception {
        var service = mock(AttractionsService.class);
        when(service.searchPlacesByCity("Paris")).thenThrow(new GeoapifyQuota.Unavailable());
        var mvc = MockMvcBuilders.standaloneSetup(new AttractionsController(service)).build();
        mvc.perform(get("/api/geoapify/places").param("city", "Paris"))
                .andExpect(status().isServiceUnavailable());
    }
}
