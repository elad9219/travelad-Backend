package com.example.travelad.service;

import com.example.travelad.beans.GooglePlaces;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

@Service
public class CityPhotoService {

    public record Photo(String provider, String url, String author,
                        String sourceUrl, String license, String licenseUrl,
                        List<String> photoAttributions) {}

    private final GooglePlacesService places;
    private final WikimediaCityPhotoService wikimedia;

    public CityPhotoService(GooglePlacesService places, WikimediaCityPhotoService wikimedia) {
        this.places = places;
        this.wikimedia = wikimedia;
    }

    public Optional<Photo> resolve(String city, String placeId, boolean googleOnly) {
        GooglePlaces place = places.findPlaceByCity(city);

        // Resolve the identity on the server, not from client-supplied coordinates.
        if (placeId == null || place == null || !Objects.equals(placeId, place.getPlaceId())
                || placeId.startsWith("unknown_") || place.getLatitude() == null
                || place.getLongitude() == null || !Double.isFinite(place.getLatitude())
                || !Double.isFinite(place.getLongitude())
                || Math.abs(place.getLatitude()) > 90 || Math.abs(place.getLongitude()) > 180) {
            return Optional.empty();
        }

        if (!googleOnly) {
            Optional<Photo> photo = wikimedia.find(city, place);
            if (photo.isPresent()) {
                return photo;
            }
        }

        // Google photo references, resolved URLs and credits are never cached here.
        places.loadPhoto(place);
        if (place.getIcon() == null || place.getIcon().isBlank()) {
            return Optional.empty();
        }

        return Optional.of(new Photo("google", place.getIcon(), null, null,
                null, null, place.getPhotoAttributions()));
    }
}