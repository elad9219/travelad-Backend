package com.example.travelad.service;

import com.example.travelad.beans.Attraction;

import java.util.*;

final class AttractionIdentity {

    private static final Map<String, String> COUNTRIES = countries();

    private AttractionIdentity() {}

    private static Map<String, String> countries() {
        Map<String, String> result = new HashMap<>();

        for (String code : Locale.getISOCountries()) {
            String name = Locale.of("", code)
                    .getDisplayCountry(Locale.ENGLISH);

            result.put(
                    AttractionImageService.normalize(name),
                    code.toLowerCase(Locale.ROOT)
            );
        }

        Map.ofEntries(
                Map.entry("UK", "gb"),
                Map.entry("USA", "us"),
                Map.entry("United States of America", "us"),
                Map.entry("South Korea", "kr"),
                Map.entry("North Korea", "kp"),
                Map.entry("Ivory Coast", "ci"),
                Map.entry("Czech Republic", "cz"),
                Map.entry("Turkey", "tr"),
                Map.entry("Türkiye", "tr"),
                Map.entry("Russia", "ru"),
                Map.entry("Vietnam", "vn"),
                Map.entry("Kosovo", "xk")
        ).forEach((name, code) ->
                result.put(AttractionImageService.normalize(name), code));

        return Map.copyOf(result);
    }

    static String countryCode(String country) {
        return country == null
                ? ""
                : COUNTRIES.getOrDefault(
                AttractionImageService.normalize(country),
                ""
        );
    }

    static String requestedCountry(String city) {
        int separator = city.lastIndexOf(',');

        return separator < 0
                ? ""
                : countryCode(city.substring(separator + 1));
    }

    static boolean matchesCountry(
            Attraction attraction,
            String expected
    ) {
        return expected.isEmpty()
                || expected.equals(countryCode(attraction.getCountry()));
    }

    static List<Attraction> distinct(List<Attraction> values) {
        List<Attraction> result = new ArrayList<>();

        for (Attraction candidate : values) {
            int match = -1;

            for (int i = 0; i < result.size(); i++) {
                if (samePlace(result.get(i), candidate)) {
                    match = i;
                    break;
                }
            }

            if (match < 0) {
                result.add(candidate);
            } else if (!hasImage(result.get(match))
                    && hasImage(candidate)) {
                result.set(match, candidate);
            }
        }

        return result;
    }

    private static boolean hasImage(Attraction attraction) {
        return attraction.getImageUrl() != null
                && !attraction.getImageUrl().isBlank();
    }

    private static boolean samePlace(Attraction a, Attraction b) {
        if (a.getName() == null || b.getName() == null) {
            return false;
        }

        String name = AttractionImageService.normalize(a.getName());

        if (name.isEmpty()
                || !name.equals(
                AttractionImageService.normalize(b.getName())
        )) {
            return false;
        }

        if (a.getLatitude() == null
                || a.getLongitude() == null
                || b.getLatitude() == null
                || b.getLongitude() == null) {
            return false;
        }

        double distance = AttractionImageService.distance(
                a.getLatitude(),
                a.getLongitude(),
                b.getLatitude(),
                b.getLongitude()
        );

        boolean samePhoto = hasImage(a)
                && Objects.equals(a.getImageUrl(), b.getImageUrl());

        return distance <= 500
                || (samePhoto && distance <= 2000);
    }
}