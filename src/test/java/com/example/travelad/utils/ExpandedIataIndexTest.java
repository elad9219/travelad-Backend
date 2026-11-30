package com.example.travelad.utils;

import com.example.travelad.service.FlightsService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

class ExpandedIataIndexTest {

    @ParameterizedTest
    @CsvSource({
            "'Astana, Kazakhstan', NQZ",
            "'Seoul, South Korea', SEL",
            "'New Delhi, Delhi, India', DEL",
            "'Mumbai, Maharashtra, India', BOM",
            "'Eilat, Southern District, Israel', ETM"
    })
    void resolvesPreviouslyMissingQualifiedDestinations(
            String city,
            String expectedCode) {

        assertEquals(
                expectedCode,
                IataCodeUtils.getIataCodeForCity(city)
        );
    }

    @ParameterizedTest
    @CsvSource({
            "'Astana, Kazakhstan'",
            "'Seoul, South Korea'",
            "'New Delhi, Delhi, India'",
            "'Mumbai, Maharashtra, India'",
            "'Eilat, Southern District, Israel'"
    })
    void generatesDemoFlightsForPreviouslyMissingDestinations(
            String city) {

        String destination =
                IataCodeUtils.getIataCodeForCity(city);

        assertNotNull(destination);

        LocalDate today = LocalDate.now();

        var offers = new FlightsService().flights(
                "TLV",
                destination,
                today.plusDays(10).toString(),
                "1",
                today.plusDays(15).toString()
        );

        assertFalse(offers.isEmpty());

        assertTrue(offers.stream().allMatch(
                offer -> "MOCK".equals(offer.getSource())
        ));
    }

    @Test
    void doesNotConfuseUnrelatedCities() {
        assertNull(
                IataCodeUtils.getIataCodeForCity("London, France")
        );

        assertNull(
                IataCodeUtils.getIataCodeForCity(
                        "Paris, Texas, United States"
                )
        );

        assertEquals(
                "PAR",
                IataCodeUtils.getIataCodeForCity("Paris, France")
        );

        assertEquals(
                "LON",
                IataCodeUtils.getIataCodeForCity(
                        "London, England, United Kingdom"
                )
        );
    }
}