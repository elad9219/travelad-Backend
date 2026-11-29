package com.example.travelad.service;

import com.example.travelad.beans.GooglePlaces;
import com.example.travelad.controller.CityPhotoController;
import com.example.travelad.controller.GooglePlacesController;
import com.example.travelad.repositories.GooglePlacesRepository;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.client.RestTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CityPhotoServiceTest {

    private static final String PAGE = """
            {"query":{"pages":[{"title":"Nashville, Tennessee",
            "coordinates":[{"lat":36.16,"lon":-86.78}],
            "pageimage":"Nashville.jpg"}]}}
            """;
    private static final String IMAGE = """
            {"query":{"pages":[{"imageinfo":[{
            "mime":"image/jpeg","width":2000,"height":1200,
            "thumburl":"https://upload.wikimedia.org/wikipedia/commons/thumb/a/ab/Nashville.jpg/1200px-Nashville.jpg",
            "descriptionurl":"https://commons.wikimedia.org/wiki/File:Nashville.jpg",
            "extmetadata":{"Artist":{"value":"<a>Jane &amp; Co</a>"},
            "LicenseShortName":{"value":"CC BY-SA 4.0"},
            "LicenseUrl":{"value":"https://creativecommons.org/licenses/by-sa/4.0/"}}}]}]}}
            """;

    private final RestTemplate http = new RestTemplate();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(http).build();
    private final WikimediaCityPhotoService wikimedia = new WikimediaCityPhotoService(http);
    private final GooglePlacesService places = mock(GooglePlacesService.class);
    private final CityPhotoService photos = new CityPhotoService(places, wikimedia);

    private static GooglePlaces place() {
        GooglePlaces place = new GooglePlaces();
        place.setPlaceId("nashville-id");
        place.setLatitude(36.16);
        place.setLongitude(-86.78);
        place.setIcon("");
        return place;
    }

    private void wiki(String page) {
        server.expect(requestTo(org.hamcrest.Matchers.startsWith("https://en.wikipedia.org/w/api.php?")))
                .andExpect(header(HttpHeaders.USER_AGENT,
                        org.hamcrest.Matchers.containsString("TraveladDemo")))
                .andRespond(withSuccess(page, MediaType.APPLICATION_JSON));
    }

    private void commons(String image) {
        server.expect(requestTo(org.hamcrest.Matchers.startsWith("https://commons.wikimedia.org/w/api.php?")))
                .andRespond(withSuccess(image, MediaType.APPLICATION_JSON));
    }

    @Test
    void metadataOnlyLookupDoesNotResolveGooglePhotos() {
        GooglePlacesRepository repository = mock(GooglePlacesRepository.class);
        GooglePhotoUrlResolver resolver = mock(GooglePhotoUrlResolver.class);
        GooglePlaces servicePlace = place();
        when(repository.findByCityIgnoreCase("nashville")).thenReturn(List.of(servicePlace));
        server.expect(request -> {
            assertTrue(request.getURI().getPath().endsWith("/details/json"));
            assertFalse(request.getURI().getQuery().contains("photos"));
        }).andRespond(withSuccess("""
                {"status":"OK","result":{"name":"Nashville","formatted_address":"Nashville, TN, USA"}}
                """, MediaType.APPLICATION_JSON));

        GooglePlacesService service = new GooglePlacesService(http, repository, resolver, "test-key");
        GooglePlaces result = service.searchPlaceByCity("Nashville", false);
        assertEquals("USA", result.getCountry());
        assertEquals("", result.getIcon());
        verifyNoInteractions(resolver);
        server.verify();
    }

    @Test
    void wikimediaIsPreferredAndCachedWithCredits() {
        when(places.findPlaceByCity("Nashville")).thenAnswer(i -> place());
        wiki(PAGE);
        commons(IMAGE);
        CityPhotoService.Photo first = photos.resolve("Nashville", "nashville-id", false).orElseThrow();
        assertEquals("wikimedia", first.provider());
        assertEquals("Jane & Co", first.author());
        assertEquals("CC BY-SA 4.0", first.license());
        assertEquals(first, photos.resolve("Nashville", "nashville-id", false).orElseThrow());
        verify(places, never()).loadPhoto(any());
        server.verify();
    }

    @Test
    void distantSameNamedCityFallsBackWithoutCachingGooglePhoto() {
        when(places.findPlaceByCity("Nashville")).thenAnswer(i -> place());
        wiki(PAGE.replace("36.16", "48.85").replace("-86.78", "2.35"));
        doAnswer(i -> {
            GooglePlaces place = i.getArgument(0);
            place.setIcon("https://lh3.googleusercontent.com/photo");
            place.setPhotoAttributions(List.of("Provider author"));
            return null;
        }).when(places).loadPhoto(any());
        assertEquals("google", photos.resolve("Nashville", "nashville-id", false).orElseThrow().provider());
        assertEquals(List.of("Provider author"),
                photos.resolve("Nashville", "nashville-id", false).orElseThrow().photoAttributions());
        verify(places, times(2)).loadPhoto(any());
        server.verify();
    }

    @Test
    void unsupportedLicenseIsRejected() {
        wiki(PAGE);
        commons(IMAGE.replace("CC BY-SA 4.0", "CC BY-NC 4.0"));
        assertTrue(wikimedia.find("Nashville", place()).isEmpty());
        server.verify();
    }

    @Test
    void mismatchedIdentityDoesNotCallEitherPhotoProvider() {
        when(places.findPlaceByCity("Nashville")).thenReturn(place());
        assertTrue(photos.resolve("Nashville", "another-place", false).isEmpty());
        verify(places, never()).loadPhoto(any());
        server.verify();
    }

    @Test
    void explicitGoogleFallbackDoesNotCallWikimediaAgain() {
        when(places.findPlaceByCity("Nashville")).thenReturn(place());
        assertTrue(photos.resolve("Nashville", "nashville-id", true).isEmpty());
        verify(places).loadPhoto(any());
        server.verify();
    }

    @Test
    void rateLimitSuppressesFurtherWikimediaRequestsAcrossCities() {
        server.expect(requestTo(org.hamcrest.Matchers.startsWith("https://en.wikipedia.org/w/api.php?")))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).header(HttpHeaders.RETRY_AFTER, "120"));
        assertTrue(wikimedia.find("Nashville", place()).isEmpty());
        assertTrue(wikimedia.find("Another city", place()).isEmpty());
        server.verify();
    }

    @Test
    void metadataRouteKeepsHistoryAndUsesPhotoFreeSearch() throws Exception {
        CityCacheService history = mock(CityCacheService.class);
        when(places.searchPlaceByCity("Nashville", false)).thenReturn(place());
        var mvc = MockMvcBuilders.standaloneSetup(new GooglePlacesController(places, history)).build();
        mvc.perform(get("/api/places/search").param("city", "Nashville")
                        .param("userId", "user-1").param("includePhoto", "false"))
                .andExpect(status().isOk());
        verify(history).addCity("user-1", "Nashville");
        verify(places, never()).searchPlaceByCity(anyString());
    }

    @Test
    void photoRouteHasNoContentWhenIdentityDoesNotMatch() throws Exception {
        when(places.findPlaceByCity("Nashville")).thenReturn(place());
        var mvc = MockMvcBuilders.standaloneSetup(new CityPhotoController(photos)).build();
        mvc.perform(get("/api/places/photo").param("city", "Nashville")
                .param("placeId", "wrong-id")).andExpect(status().isNoContent());
        verify(places, never()).loadPhoto(any());
    }
}