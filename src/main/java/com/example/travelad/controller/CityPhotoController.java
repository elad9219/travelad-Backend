package com.example.travelad.controller;

import com.example.travelad.service.CityCacheService;
import com.example.travelad.service.CityPhotoService;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@CrossOrigin(origins = "*")
@RequestMapping("/api/places")
public class CityPhotoController {

    private final CityPhotoService photos;

    public CityPhotoController(CityPhotoService photos) {
        this.photos = photos;
    }

    @GetMapping("/photo")
    public ResponseEntity<CityPhotoService.Photo> photo(
            @RequestParam("city") String city,
            @RequestParam("placeId") String placeId,
            @RequestParam(value = "source", defaultValue = "auto") String source) {
        String normalized = CityCacheService.normalizeCity(city);
        if (placeId.isBlank() || placeId.length() > 512
                || !("auto".equals(source) || "google".equals(source))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }

        return photos.resolve(normalized, placeId, "google".equals(source))
                .map(photo -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(photo))
                .orElseGet(() -> ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build());
    }
}