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

class AttractionImageDiscoveryServiceTest {

    private final ObjectMapper json = new ObjectMapper();

    private Attraction museum() {
        Attraction a = new Attraction();

        a.setName("Museum of the History of Polish Jews");
        a.setLatitude(52.2493716);
        a.setLongitude(20.9931609);

        return a;
    }

    @Test
    void discoversNearbyArticleWithLongerNameAndLicensedPhoto()
            throws Exception {

        RestTemplate http = new RestTemplate();

        MockRestServiceServer server =
                MockRestServiceServer.bindTo(http).build();

        AttractionImageDiscoveryService service =
                new AttractionImageDiscoveryService(http);

        Attraction a = museum();

        server.expect(requestTo(containsString("en.wikipedia.org")))
                .andRespond(withSuccess(
                        "{\"query\":{\"pages\":{}}}",
                        MediaType.APPLICATION_JSON
                ));

        server.expect(requestTo(containsString("en.wikipedia.org")))
                .andExpect(queryParam("generator", "geosearch"))
                .andRespond(withSuccess("""
                        {
                          "query": {
                            "pages": {
                              "1": {
                                "title": "POLIN Museum of the History of Polish Jews",
                                "coordinates": [
                                  {
                                    "lat": 52.24944,
                                    "lon": 20.99306
                                  }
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
                Map.of(a, json.readTree("""
                        {
                          "categories": [
                            "entertainment.museum"
                          ]
                        }
                        """)),
                "us"
        ).complete);

        assertNotNull(a.getImageUrl());
        assertEquals("CC BY 4.0", a.getImageLicense());

        server.verify();
    }

    @Test
    void rejectsDifferentNearbyNameAndDistantMatchingName()
            throws Exception {

        assertNull(
                AttractionImageDiscoveryService.chooseFile(
                        museum(),
                        json.readTree("""
                                {
                                  "1": {
                                    "title": "Warsaw Museum",
                                    "coordinates": [
                                      {
                                        "lat": 52.24944,
                                        "lon": 20.99306
                                      }
                                    ],
                                    "pageimage": "Wrong.jpg"
                                  },
                                  "2": {
                                    "title": "Museum of the History of Polish Jews",
                                    "coordinates": [
                                      {
                                        "lat": 53,
                                        "lon": 20.99306
                                      }
                                    ],
                                    "pageimage": "Far.jpg"
                                  }
                                }
                                """)
                )
        );
    }

    @Test
    void rejectsAmbiguousMatchesAndGenericSubstring()
            throws Exception {

        assertFalse(
                AttractionImageDiscoveryService.matchesName(
                        "Museum",
                        "Warsaw Museum"
                )
        );

        assertNull(
                AttractionImageDiscoveryService.chooseFile(
                        museum(),
                        json.readTree("""
                                {
                                  "1": {
                                    "title": "POLIN Museum of the History of Polish Jews",
                                    "coordinates": [
                                      {
                                        "lat": 52.24944,
                                        "lon": 20.99306
                                      }
                                    ],
                                    "pageimage": "One.jpg"
                                  },
                                  "2": {
                                    "title": "Museum of the History of Polish Jews",
                                    "coordinates": [
                                      {
                                        "lat": 52.24944,
                                        "lon": 20.99306
                                      }
                                    ],
                                    "pageimage": "Two.jpg"
                                  }
                                }
                                """)
                )
        );
    }
}