package com.example.travelad.utils;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

class DestinationInputTest {
    @ParameterizedTest
    @ValueSource(strings = {"São Paulo", "St. John's", "Baden-Baden", "東京",
            "Washington, D.C.", "A+B%20C", "Gdańsk", "  London  ", "B2"})
    void validCityNames(String value) {
        assertTrue(DestinationInput.isCity(value));
        assertTrue(DestinationInput.isWeatherLocation(value));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "*^#", "123", "😀", "\u200B", "Paris\u0001",
            "Paris\u202E", "90.1,0", "0,-181", "1e999,0"})
    void invalidLocations(String value) {
        assertFalse(DestinationInput.isCity(value));
        assertFalse(DestinationInput.isWeatherLocation(value));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0,0", "51.5,-0.12", "90,180", "-90,-180", "1e-7, 0"})
    void weatherCoordinatesAreNotCityNames(String value) {
        assertFalse(DestinationInput.isCity(value));
        assertTrue(DestinationInput.isWeatherLocation(value));
    }
}
