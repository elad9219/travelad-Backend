package com.example.travelad.service;

import com.example.travelad.beans.Attraction;
import com.example.travelad.beans.AttractionCacheStatus;
import com.example.travelad.repositories.AttractionCacheStatusRepository;
import com.example.travelad.repositories.AttractionRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import java.util.List;
import java.util.Optional;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class AttractionIdentityTest {

    private final AttractionRepository repository =
            mock(AttractionRepository.class);

    private final AttractionCacheStatusRepository statuses =
            mock(AttractionCacheStatusRepository.class);

    private final AttractionImageService images =
            mock(AttractionImageService.class);

    private final RestTemplate http = new RestTemplate();

    private final GeoapifyQuota quota = mock(GeoapifyQuota.class);

    private final AttractionsService service =
            new AttractionsService(repository, statuses, images, "test-key", http, quota);

    @BeforeEach
    void allowRefresh() {
        when(quota.reserveRefresh()).thenReturn(true);
    }

    private final MockRestServiceServer server =
            MockRestServiceServer.bindTo(http).build();

    private Attraction attraction(
            String name,
            String country,
            double lat,
            double lon,
            String photo
    ) {
        Attraction a = new Attraction();

        a.setName(name);
        a.setCountry(country);
        a.setLatitude(lat);
        a.setLongitude(lon);
        a.setImageUrl(photo);
        a.setSelectionVersion(3);

        return a;
    }

    @Test
    void recognizesQualifiedCountriesWithoutMistakingRegionsForCountries() {
        assertEquals("pl",
                AttractionIdentity.requestedCountry("Warsaw, Mazovia, Poland"));

        assertEquals("us",
                AttractionIdentity.requestedCountry("Warsaw, Indiana, United States"));

        assertEquals("kr",
                AttractionIdentity.requestedCountry("Seoul, South Korea"));

        assertEquals("gb",
                AttractionIdentity.requestedCountry("London, UK"));

        assertEquals("",
                AttractionIdentity.requestedCountry("Warsaw, Indiana"));

        assertEquals("",
                AttractionIdentity.requestedCountry("Warsaw"));
    }

    @Test
    void wrongCountryCacheIsNotServedEvenWhenProviderFails() {
        String city = "warsaw, mazovia, poland";

        AttractionCacheStatus status = new AttractionCacheStatus(city, true);
        status.setVersion(3);
        status.setRefreshedAt(System.currentTimeMillis());

        when(statuses.findById(city)).thenReturn(Optional.of(status));

        when(repository.findByCityIgnoreCase(city)).thenReturn(List.of(
                attraction("Wrong museum", "United States", 41.23, -85.85, null)
        ));

        server.expect(requestTo(containsString("/geocode/search")))
                .andExpect(queryParam("filter", "countrycode:pl"))
                .andRespond(withSuccess("""
                        {
                          "features": [{
                            "properties": {
                              "place_id": "wrong-city",
                              "lat": 41.23,
                              "lon": -85.85,
                              "country_code": "us"
                            }
                          }]
                        }
                        """, MediaType.APPLICATION_JSON));

        assertThrows(
                IllegalStateException.class,
                () -> service.searchPlacesByCity(city)
        );

        assertThrows(
                IllegalStateException.class,
                () -> service.searchPlacesByCity(city)
        );

        verify(repository, never()).saveAll(anyList());
        verifyNoInteractions(images);

        assertFalse(status.isComplete());

        server.verify();
    }

    @Test
    void sameNameNearbyOrSamePhotoIsDeduplicatedWithoutMergingDistantPlaces() {
        Attraction original = attraction(
                "Dolmabahçe Palace", "Turkey", 41.039, 29.001, null);

        Attraction pictured = attraction(
                "Dolmabahce Palace", "Turkey", 41.040, 29.001, "photo");

        Attraction duplicate = attraction(
                "Dolmabahçe Palace", "Turkey", 41.050, 29.001, "photo");

        Attraction distant = attraction(
                "Dolmabahçe Palace", "Turkey", 41.090, 29.001, "photo");

        Attraction different = attraction(
                "Palace Museum", "Turkey", 41.040, 29.001, "photo");

        assertEquals(
                List.of(pictured, distant, different),
                AttractionIdentity.distinct(
                        List.of(original, pictured, duplicate, distant, different)
                )
        );
    }

    @Test
    void deduplicatesExistingCachedSelectionsWithoutCallingProviders() {
        String city = "istanbul, turkey";

        Attraction a = attraction(
                "Dolmabahçe Palace", "Turkey", 41.039, 29.001, "photo");

        Attraction b = attraction(
                "Dolmabahce Palace", "Türkiye", 41.040, 29.001, "photo");

        a.setDisplayOrder(0);
        b.setDisplayOrder(1);

        AttractionCacheStatus status = new AttractionCacheStatus(city, true);
        status.setVersion(3);
        status.setRefreshedAt(System.currentTimeMillis());

        when(statuses.findById(city)).thenReturn(Optional.of(status));
        when(repository.findByCityIgnoreCase(city)).thenReturn(List.of(a, b));

        assertEquals(List.of(a), service.searchPlacesByCity(city));

        verifyNoInteractions(images);
        verify(repository, never()).saveAll(anyList());

        server.verify();
    }

    @Test
    void refreshReplacesWrongCountryCacheAndDeduplicatesNewSelection() {
        String city = "warsaw, mazovia, poland";

        Attraction wrong = attraction(
                "Wrong museum", "United States", 41.23, -85.85, null);

        wrong.setId(1L);

        AttractionCacheStatus status = new AttractionCacheStatus(city, true);
        status.setVersion(3);
        status.setRefreshedAt(System.currentTimeMillis());

        when(statuses.findById(city)).thenReturn(Optional.of(status));
        when(repository.findByCityIgnoreCase(city)).thenReturn(List.of(wrong));

        when(images.enrich(anyList(), anyMap(), anyString()))
                .thenReturn(new AttractionImageService.Result());

        server.expect(requestTo(containsString("/geocode/search")))
                .andExpect(queryParam("filter", "countrycode:pl"))
                .andRespond(withSuccess("""
                        {
                          "features": [{
                            "properties": {
                              "place_id": "warsaw-pl",
                              "lat": 52.23,
                              "lon": 21.01,
                              "country_code": "pl",
                              "country": "Poland"
                            }
                          }]
                        }
                        """, MediaType.APPLICATION_JSON));

        server.expect(requestTo(containsString("/v2/places")))
                .andExpect(queryParam("filter", "place:warsaw-pl"))
                .andRespond(withSuccess("""
                        {
                          "features": [
                            {
                              "properties": {
                                "name": "Museum",
                                "country": "Poland",
                                "lat": 52.23,
                                "lon": 21.01,
                                "categories": ["tourism.sights"]
                              }
                            },
                            {
                              "properties": {
                                "name": "Museum",
                                "country": "Poland",
                                "lat": 52.231,
                                "lon": 21.01,
                                "categories": ["tourism.sights"]
                              }
                            },
                            {
                              "properties": {
                                "name": "Wrong museum",
                                "country": "United States",
                                "lat": 41.23,
                                "lon": -85.85,
                                "categories": ["tourism.sights"]
                              }
                            }
                          ]
                        }
                        """, MediaType.APPLICATION_JSON));

        for (int i = 0; i < 2; i++) {
            server.expect(requestTo(containsString("/v2/places")))
                    .andRespond(withSuccess(
                            "{\"features\":[]}",
                            MediaType.APPLICATION_JSON
                    ));
        }

        List<Attraction> selected = service.searchPlacesByCity(city);

        assertEquals(1, selected.size());
        assertEquals("Poland", selected.getFirst().getCountry());
        assertNull(wrong.getSelectionVersion());

        verify(repository).saveAll(argThat(values -> {
            List<Attraction> saved = (List<Attraction>) values;

            return saved.size() == 2
                    && saved.contains(wrong)
                    && saved.contains(selected.getFirst());
        }));

        server.verify();
    }
}
