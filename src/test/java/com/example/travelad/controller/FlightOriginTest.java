package com.example.travelad.controller;

import com.example.travelad.config.PublicRequestLimits;
import com.example.travelad.service.FlightsService;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(FlightsController.class)
@Import(FlightsService.class)
class FlightOriginTest {

    @MockitoBean
    private PublicRequestLimits publicRequestLimits;

    @Autowired
    private MockMvc mvc;

    @ParameterizedTest
    @ValueSource(strings = {
            "Tel Aviv",
            "Tel Aviv, Israel",
            "Tel Aviv-Yafo, Israel",
            "TLV"
    })
    void rejectsSameOriginWithSafeSpecificDescription(String city)
            throws Exception {

        mvc.perform(get("/flights").param("city", city))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.description")
                        .value("Origin and destination must differ"));
    }

    @Test
    void advancedSearchIdentifiesAliasesOfTheSameAirport()
            throws Exception {

        mvc.perform(get("/flights/advancedFlightSearch")
                        .param("origin", "TLV")
                        .param("destination", "Tel Aviv, Israel")
                        .param("departDate",
                                LocalDate.now().plusDays(10).toString())
                        .param("adults", "1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.description")
                        .value("Origin and destination must differ"));
    }

    @Test
    void otherBadRequestsRetainTheGenericDescription() throws Exception {
        mvc.perform(get("/flights").param("city", " "))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.description").value(
                        "The request could not be processed. Please check your input."
                ));
    }
}
