package com.example.travelad.service;

import com.example.travelad.beans.Attraction;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class AttractionLocalImageTest {

    @Test
    void localTitleFindsLicensedImageWhenEnglishTitleIsMissing()
            throws Exception {

        RestTemplate http = new RestTemplate();

        MockRestServiceServer server =
                MockRestServiceServer.bindTo(http).build();

        AttractionImageService service =
                new AttractionImageService(http);

        Attraction a = new Attraction();

        a.setName("Local museum");
        a.setLatitude(52.23);
        a.setLongitude(21.01);

        server.expect(requestTo(containsString("en.wikipedia.org")))
                .andRespond(withSuccess(
                        "{\"query\":{\"pages\":{}}}",
                        MediaType.APPLICATION_JSON
                ));

        server.expect(requestTo(containsString("pl.wikipedia.org")))
                .andExpect(queryParam("titles", "Muzeum%20lokalne"))
                .andRespond(withSuccess("""
                        {
                          "query": {
                            "pages": {
                              "1": {
                                "title": "Muzeum lokalne",
                                "coordinates": [
                                  {"lat": 52.23, "lon": 21.01}
                                ],
                                "pageimage": "Museum.jpg"
                              }
                            }
                          }
                        }
                        """, MediaType.APPLICATION_JSON));

        server.expect(requestTo(containsString("commons.wikimedia.org")))
                .andExpect(queryParam("titles", "File:Museum.jpg"))
                .andRespond(withSuccess("""
                        {
                          "query": {
                            "pages": {
                              "1": {
                                "title": "File:Museum.jpg",
                                "imageinfo": [{
                                  "thumburl": "https://upload.wikimedia.org/wikipedia/commons/a/a1/Museum.jpg",
                                  "descriptionurl": "https://commons.wikimedia.org/wiki/File:Museum.jpg",
                                  "mime": "image/jpeg",
                                  "width": 1200,
                                  "height": 800,
                                  "extmetadata": {
                                    "LicenseShortName": {
                                      "value": "CC BY 4.0"
                                    },
                                    "Artist": {
                                      "value": "Photographer"
                                    }
                                  }
                                }]
                              }
                            }
                          }
                        }
                        """, MediaType.APPLICATION_JSON));

        assertTrue(service.enrich(
                List.of(a),
                Map.of(a, new ObjectMapper().readTree("""
                        {
                          "name": "Muzeum lokalne",
                          "datasource": {
                            "raw": {
                              "name": "Muzeum lokalne"
                            }
                          }
                        }
                        """)),
                "pl"
        ).complete);

        assertNotNull(a.getImageUrl());
        assertEquals("CC BY 4.0", a.getImageLicense());

        server.verify();
    }

    @Test
    void supportsLocalLanguagesWithoutConstructingArbitraryHosts() {
        assertEquals("pl", AttractionWikiLanguages.local("PL"));
        assertEquals("ko", AttractionWikiLanguages.local("kr"));
        assertEquals("tr", AttractionWikiLanguages.local("tr"));

        assertNull(AttractionWikiLanguages.local("us"));
        assertNull(AttractionWikiLanguages.local("invalid.example"));
    }
}