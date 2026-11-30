package com.example.travelad.service;

import com.example.travelad.beans.Attraction;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AttractionRankingTest {

    private final ObjectMapper json = new ObjectMapper();

    private JsonNode category(String value) throws Exception {
        return json.readTree(
                "{\"categories\":[\"" + value + "\"]}"
        );
    }

    private Attraction pictured(String url) {
        Attraction attraction = new Attraction();
        attraction.setImageUrl(url);

        return attraction;
    }

    @Test
    void photoImprovesRankingAmongComparableAttractions()
            throws Exception {

        JsonNode museum = category("entertainment.museum");

        assertTrue(
                AttractionsService.selectionScore(
                        pictured("photo"),
                        museum,
                        2
                ) > AttractionsService.selectionScore(
                        pictured(null),
                        museum,
                        3
                )
        );
    }

    @Test
    void majorUnpicturedLandmarkStillOutranksMinorPicturedPlace()
            throws Exception {

        assertTrue(
                AttractionsService.selectionScore(
                        pictured(null),
                        category("tourism.sights.castle"),
                        50
                ) > AttractionsService.selectionScore(
                        pictured("photo"),
                        category("tourism.sights.memorial"),
                        1
                )
        );
    }

    @Test
    void missingPhotosAndUnsupportedCategoriesReceiveNoBonus()
            throws Exception {

        JsonNode museum = category("entertainment.museum");

        assertEquals(
                AttractionsService.score(museum, 1),
                AttractionsService.selectionScore(
                        pictured(" "),
                        museum,
                        1
                )
        );

        assertEquals(
                0,
                AttractionsService.selectionScore(
                        pictured("photo"),
                        category("office"),
                        50
                )
        );
    }
}