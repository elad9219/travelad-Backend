package com.example.travelad.service;

import com.example.travelad.beans.Attraction;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.text.Normalizer;
import java.util.*;

@Service
@Primary
public class AttractionImageDiscoveryService
        extends AttractionImageService {

    private static final int MAX_SEARCHES = 6;
    private static final long BUDGET_MS = 45_000;

    public AttractionImageDiscoveryService() {
        super();
    }

    AttractionImageDiscoveryService(RestTemplate http) {
        super(http);
    }

    @Override
    Result enrich(
            List<Attraction> places,
            Map<Attraction, JsonNode> properties,
            String countryCode
    ) {
        long deadline = System.currentTimeMillis() + BUDGET_MS;

        Result result = super.enrich(
                places,
                properties,
                countryCode
        );

        if (!result.complete
                || System.currentTimeMillis() >= deadline) {
            return result;
        }

        List<Attraction> ranked = new ArrayList<>(places);

        ranked.sort(
                Comparator.comparingDouble((Attraction a) ->
                                AttractionsService.score(
                                        properties.get(a),
                                        result.sitelinks.getOrDefault(a, 0)
                                )
                        )
                        .reversed()
                        .thenComparing(a -> a.getImageUrl() == null)
                        .thenComparing(Attraction::getName)
        );

        List<Attraction> missing = AttractionIdentity.distinct(ranked)
                .stream()
                .limit(20)
                .filter(a -> a.getImageUrl() == null
                        || a.getImageUrl().isBlank())
                .toList();

        Map<Attraction, String> candidates =
                new LinkedHashMap<>();

        int searches = 0;

        try {
            for (Attraction place : missing) {
                if (System.currentTimeMillis() + 13_000 >= deadline) {
                    break;
                }

                String direct = reference(
                        properties.get(place),
                        "wikimedia_commons"
                );

                if (direct.startsWith("File:")
                        && validFile(direct.substring(5))) {
                    candidates.put(place, direct);
                    continue;
                }

                if (searches >= MAX_SEARCHES
                        || place.getLatitude() == null
                        || place.getLongitude() == null) {
                    continue;
                }

                searches++;

                JsonNode response = get(
                        UriComponentsBuilder
                                .fromUriString(
                                        "https://en.wikipedia.org/w/api.php"
                                )
                                .queryParam("action", "query")
                                .queryParam("format", "json")
                                .queryParam("generator", "geosearch")
                                .queryParam(
                                        "ggscoord",
                                        place.getLatitude()
                                                + "|"
                                                + place.getLongitude()
                                )
                                .queryParam("ggsradius", 200)
                                .queryParam("ggslimit", 20)
                                .queryParam("ggsnamespace", 0)
                                .queryParam(
                                        "prop",
                                        "coordinates|pageimages|pageprops"
                                )
                                .queryParam("colimit", 20)
                                .queryParam("piprop", "name")
                                .queryParam("pilicense", "free")
                                .queryParam("pilimit", 20),
                        deadline
                );

                JsonNode pages = response.path("query").path("pages");

                if (!pages.isMissingNode() && !pages.isObject()) {
                    throw new IllegalStateException(
                            "Invalid nearby pages"
                    );
                }

                String file = chooseFile(place, pages);

                if (file != null) {
                    candidates.put(place, file);
                }
            }

            if (!candidates.isEmpty()) {
                String titles = String.join(
                        "|",
                        new LinkedHashSet<>(candidates.values())
                );

                JsonNode pages = get(
                        UriComponentsBuilder
                                .fromUriString(
                                        "https://commons.wikimedia.org/w/api.php"
                                )
                                .queryParam("action", "query")
                                .queryParam("format", "json")
                                .queryParam("titles", titles)
                                .queryParam("redirects", 1)
                                .queryParam("prop", "imageinfo")
                                .queryParam("iiurlwidth", 640)
                                .queryParam(
                                        "iiprop",
                                        "url|extmetadata|mime|size"
                                ),
                        deadline
                ).path("query").path("pages");

                if (!pages.isObject()) {
                    throw new IllegalStateException(
                            "Invalid nearby image metadata"
                    );
                }

                for (var entry : candidates.entrySet()) {
                    for (JsonNode page : pages) {
                        if (fileKey(entry.getValue()).equals(
                                fileKey(page.path("title").asText())
                        ) && applyImage(
                                entry.getKey(),
                                page.path("imageinfo").path(0)
                        )) {
                            break;
                        }
                    }
                }
            }
        } catch (Exception ex) {
            result.complete = false;
        }

        return result;
    }

    static String chooseFile(
            Attraction place,
            JsonNode pages
    ) {
        String found = null;

        for (JsonNode page : pages) {
            String file = page.path("pageimage").asText();

            if (page.path("pageprops").has("disambiguation")
                    || !validFile(file)
                    || !near(
                    place,
                    page.path("coordinates").path(0),
                    150
            )
                    || !matchesName(
                    place.getName(),
                    page.path("title").asText()
            )) {
                continue;
            }

            String title = "File:" + file;

            if (found != null && !found.equals(title)) {
                return null;
            }

            found = title;
        }

        return found;
    }

    private static String words(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFKD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^\\p{L}\\p{N}]+", " ")
                .trim();
    }

    static boolean matchesName(
            String name,
            String title
    ) {
        if (name == null || title == null) {
            return false;
        }

        String a = words(name);
        String b = words(title);

        if (a.isBlank() || b.isBlank()) {
            return false;
        }

        if (a.equals(b)) {
            return true;
        }

        String shorter = a.length() <= b.length() ? a : b;
        String longer = a.length() <= b.length() ? b : a;

        return shorter.split(" ").length >= 3
                && (" " + longer + " ")
                .contains(" " + shorter + " ");
    }

    private static boolean validFile(String file) {
        return file != null
                && !file.isBlank()
                && file.length() <= 240
                && !file.contains("|")
                && file.codePoints().noneMatch(Character::isISOControl)
                && file.toLowerCase(Locale.ROOT)
                .matches(".+\\.(jpg|jpeg|png|webp)");
    }

    private static String fileKey(String value) {
        return value.replace('_', ' ').trim();
    }
}