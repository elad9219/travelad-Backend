package com.example.travelad.service;

import com.example.travelad.beans.GooglePlaces;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.HtmlUtils;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.text.Normalizer;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.Semaphore;

@Service
public class WikimediaCityPhotoService {

    private static final Logger log = LoggerFactory.getLogger(WikimediaCityPhotoService.class);
    private static final String WIKI = "https://en.wikipedia.org/w/api.php";
    private static final String COMMONS = "https://commons.wikimedia.org/w/api.php";
    private static final long FOUND_TTL = Duration.ofHours(24).toMillis();
    private static final long MISSING_TTL = Duration.ofMinutes(10).toMillis();
    private static final long FAILURE_COOLDOWN = Duration.ofMinutes(1).toMillis();
    private static final String USER_AGENT =
            "TraveladDemo/4.0 (https://github.com/elad9219/travelad-Backend)";

    private record CacheKey(String placeId, String city) {}
    private record Cached(Optional<CityPhotoService.Photo> photo, long expiresAt) {}

    private final RestTemplate http;
    private final ObjectMapper json = new ObjectMapper();
    private final Semaphore permit = new Semaphore(1);
    private final Map<CacheKey, Cached> cache = new LinkedHashMap<>(128, 0.75f, true);
    private volatile long unavailableUntil;

    public WikimediaCityPhotoService(RestTemplate http) {
        this.http = http;
    }

    public Optional<CityPhotoService.Photo> find(String city, GooglePlaces place) {
        CacheKey key = new CacheKey(place.getPlaceId(), normalize(city));
        Cached existing = cached(key);
        if (existing != null) {
            return existing.photo();
        }
        if (System.currentTimeMillis() < unavailableUntil || !permit.tryAcquire()) {
            return Optional.empty();
        }
        try {
            existing = cached(key);
            if (existing != null) {
                return existing.photo();
            }
            if (System.currentTimeMillis() < unavailableUntil) {
                return Optional.empty();
            }
            Optional<CityPhotoService.Photo> photo = lookup(city, place);
            remember(key, photo);
            return photo;
        } catch (HttpStatusCodeException e) {
            pause(e.getResponseHeaders());
            log.warn("City image provider unavailable (HTTP {})", e.getStatusCode().value());
            return Optional.empty();
        } catch (Exception e) {
            pause(null);
            log.warn("City image provider unavailable ({})", e.getClass().getSimpleName());
            return Optional.empty();
        } finally {
            permit.release();
        }
    }

    private synchronized Cached cached(CacheKey key) {
        Cached hit = cache.get(key);
        if (hit != null && hit.expiresAt() <= System.currentTimeMillis()) {
            cache.remove(key);
            return null;
        }
        return hit;
    }

    private synchronized void remember(CacheKey key, Optional<CityPhotoService.Photo> photo) {
        cache.put(key, new Cached(photo, System.currentTimeMillis()
                + (photo.isPresent() ? FOUND_TTL : MISSING_TTL)));
        while (cache.size() > 256) {
            cache.remove(cache.keySet().iterator().next());
        }
    }

    private void pause(HttpHeaders headers) {
        long now = System.currentTimeMillis();
        long until = now + FAILURE_COOLDOWN;
        String retryAfter = headers == null ? null : headers.getFirst(HttpHeaders.RETRY_AFTER);
        if (retryAfter != null) {
            try {
                long seconds = Long.parseLong(retryAfter.trim());
                if (seconds > 0) {
                    until = Math.max(until, Math.addExact(now, Math.multiplyExact(seconds, 1000)));
                }
            } catch (ArithmeticException e) {
                until = Long.MAX_VALUE;
            } catch (NumberFormatException e) {
                try {
                    until = Math.max(until, ZonedDateTime.parse(retryAfter,
                            DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli());
                } catch (DateTimeException ignored) {
                    // Use the default cooldown for malformed headers.
                }
            }
        }
        unavailableUntil = Math.max(unavailableUntil, until);
    }

    private Optional<CityPhotoService.Photo> lookup(String city, GooglePlaces place) throws Exception {
        if (city.contains("|")) {
            return Optional.empty();
        }
        String[] parts = city.split(",", -1);
        String name = normalize(parts[0]);
        if (name.isBlank()) {
            return Optional.empty();
        }

        // Include the qualified title and its progressively shorter variants.
        Set<String> titles = new LinkedHashSet<>();
        StringBuilder title = new StringBuilder();
        for (String part : parts) {
            if (!part.isBlank() && titles.size() < 4) {
                if (!title.isEmpty()) title.append(", ");
                title.append(part.trim());
                titles.add(title.toString());
            }
        }

        JsonNode pages = get(WIKI, Map.of(
                "titles", String.join("|", titles),
                "redirects", "1",
                "prop", "coordinates|pageprops|pageimages",
                "ppprop", "disambiguation",
                "piprop", "name",
                "pilicense", "free"
        )).path("query").path("pages");
        if (!pages.isArray()) {
            throw new IllegalStateException("Invalid Wikipedia response");
        }

        Set<String> images = new LinkedHashSet<>();
        for (JsonNode page : pages) {
            if (page.has("missing") || page.path("pageprops").has("disambiguation")
                    || !name.equals(normalize(page.path("title").asText().split("[,(]")[0]))
                    || !near(place, page.path("coordinates").path(0))) {
                continue;
            }
            String file = page.path("pageimage").asText("");
            if (file.length() <= 512 && !file.contains("|")
                    && file.toLowerCase(Locale.ROOT).matches(".+\\.(jpg|jpeg|png|webp)")) {
                images.add(file);
            }
        }
        if (images.size() != 1) {
            return Optional.empty();
        }

        JsonNode files = get(COMMONS, Map.of(
                "titles", "File:" + images.iterator().next(),
                "redirects", "1",
                "prop", "imageinfo",
                "iiprop", "url|size|mime|extmetadata",
                "iiurlwidth", "1200",
                "iiextmetadatafilter", "Artist|LicenseShortName|LicenseUrl|Restrictions"
        )).path("query").path("pages");
        if (!files.isArray()) {
            throw new IllegalStateException("Invalid Commons response");
        }
        if (files.size() != 1) {
            return Optional.empty();
        }
        JsonNode info = files.path(0).path("imageinfo").path(0);
        JsonNode metadata = info.path("extmetadata");
        String author = plain(metadata.path("Artist").path("value").asText(""));
        String license = plain(metadata.path("LicenseShortName").path("value").asText(""));
        String licenseUrl = metadata.path("LicenseUrl").path("value").asText("").trim();
        if (licenseUrl.startsWith("http://creativecommons.org/")) {
            licenseUrl = "https://" + licenseUrl.substring(7);
        }
        String imageUrl = info.path("thumburl").asText("");
        String sourceUrl = info.path("descriptionurl").asText("");
        int width = info.path("width").asInt(0);
        int height = info.path("height").asInt(0);

        if (width < 900 || height < 450 || width < height * 1.15
                || !Set.of("image/jpeg", "image/png", "image/webp").contains(info.path("mime").asText())
                || !plain(metadata.path("Restrictions").path("value").asText("")).isBlank()
                || author.isBlank() || author.length() > 1500
                || !supportedLicense(license, licenseUrl)
                || !(safeUrl(imageUrl, "upload.wikimedia.org", "/wikipedia/commons/")
                || safeUrl(imageUrl, "thumb.wikimedia.org", "/wikipedia/commons/"))
                || !safeUrl(sourceUrl, "commons.wikimedia.org", "/wiki/File:")) {
            return Optional.empty();
        }
        return Optional.of(new CityPhotoService.Photo("wikimedia", imageUrl, author,
                sourceUrl, license, licenseUrl, List.of()));
    }

    private JsonNode get(String endpoint, Map<String, String> parameters) throws Exception {
        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(endpoint);
        Map<String, String> values = new LinkedHashMap<>(parameters);
        values.put("action", "query");
        values.put("format", "json");
        values.put("formatversion", "2");
        values.put("maxlag", "5");
        values.forEach((k, v) -> builder.queryParam(k, "{" + k + "}"));
        URI uri = builder.encode().buildAndExpand(values).toUri();
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.USER_AGENT, USER_AGENT);
        ResponseEntity<String> response = http.exchange(uri, HttpMethod.GET,
                new HttpEntity<Void>(headers), String.class);
        JsonNode result = json.readTree(response.getBody() == null ? "{}" : response.getBody());
        if (result.has("error") || result.has("errors")) {
            pause(response.getHeaders());
            throw new IllegalStateException("Wikimedia API error");
        }
        return result;
    }

    private static boolean near(GooglePlaces place, JsonNode coordinates) {
        if (!"earth".equals(coordinates.path("globe").asText("earth"))
                || !coordinates.path("lat").isNumber() || !coordinates.path("lon").isNumber()) {
            return false;
        }
        double lat = coordinates.path("lat").asDouble();
        double lon = coordinates.path("lon").asDouble();
        if (!Double.isFinite(lat) || !Double.isFinite(lon)
                || Math.abs(lat) > 90 || Math.abs(lon) > 180) {
            return false;
        }
        double a = Math.sin(Math.toRadians(lat - place.getLatitude()) / 2);
        double b = Math.sin(Math.toRadians(lon - place.getLongitude()) / 2);
        double h = a * a + Math.cos(Math.toRadians(lat))
                * Math.cos(Math.toRadians(place.getLatitude())) * b * b;
        return 6371 * 2 * Math.asin(Math.sqrt(Math.min(1, Math.max(0, h)))) <= 10;
    }

    static boolean supportedLicense(String license, String url) {
        if ("CC0".equals(license)) {
            return url.matches("https://creativecommons\\.org/publicdomain/zero/1\\.0/?");
        }
        if (!license.matches("CC BY(?:-SA)? (?:2\\.0|2\\.5|3\\.0|4\\.0)")) {
            return false;
        }
        String[] parts = license.split(" ");
        String type = parts[1].toLowerCase(Locale.ROOT);
        String expected = "https://creativecommons.org/licenses/" + type + "/" + parts[2];
        return url.equals(expected) || url.equals(expected + "/");
    }

    private static boolean safeUrl(String value, String host, String pathPrefix) {
        try {
            URI uri = URI.create(value);
            return value.length() <= 4096 && "https".equals(uri.getScheme())
                    && host.equalsIgnoreCase(uri.getHost()) && uri.getUserInfo() == null
                    && uri.getPort() == -1 && uri.getFragment() == null
                    && uri.getPath().startsWith(pathPrefix);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static String plain(String value) {
        return HtmlUtils.htmlUnescape(value.replaceAll("<[^>]*>", " "))
                .replaceAll("\\s+", " ").trim();
    }

    private static String normalize(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "").trim().toLowerCase(Locale.ROOT);
    }
}