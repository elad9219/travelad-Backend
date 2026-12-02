package com.example.travelad.beans;

import jakarta.persistence.*;

@Entity
public class Attraction {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String name;
    private String city;
    private String country;
    @Column(columnDefinition = "TEXT")
    private String description;
    private String address;
    private String phone;
    private String website;
    private String openingHours;
    @Column(length = 2048)
    private String imageUrl;
    private Double latitude;
    private Double longitude;
    @Column(length = 2048)
    private String imagePageUrl;
    @Column(columnDefinition = "TEXT")
    private String imageAttribution;
    private String imageLicense;
    private Integer selectionVersion;
    private Integer displayOrder;

    public Attraction() {
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = boundedText(name);
    }

    public String getCity() {
        return city;
    }

    public void setCity(String city) {
        this.city = city;
    }

    public String getCountry() {
        return country;
    }

    public void setCountry(String country) {
        this.country = boundedText(country);
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = cleanText(description);
    }

    public String getAddress() {
        return address;
    }

    public void setAddress(String address) {
        this.address = boundedText(address);
    }

    public String getPhone() {
        return phone;
    }

    public void setPhone(String phone) {
        this.phone = completeField(phone);
    }

    public String getWebsite() {
        return website;
    }

    public void setWebsite(String website) {
        this.website = completeField(website);
    }

    public String getOpeningHours() {
        return openingHours;
    }

    public void setOpeningHours(String openingHours) {
        this.openingHours = completeField(openingHours);
    }

    public String getImageUrl() {
        return imageUrl;
    }

    public void setImageUrl(String imageUrl) {
        this.imageUrl = imageUrl;
    }

    public Double getLatitude() {
        return latitude;
    }

    public void setLatitude(Double latitude) {
        this.latitude = latitude;
    }

    public Double getLongitude() {
        return longitude;
    }

    public void setLongitude(Double longitude) {
        this.longitude = longitude;
    }

    public String getImagePageUrl() {
        return imagePageUrl;
    }

    public void setImagePageUrl(String imagePageUrl) {
        this.imagePageUrl = imagePageUrl;
    }

    public String getImageAttribution() {
        return imageAttribution;
    }

    public void setImageAttribution(String imageAttribution) {
        this.imageAttribution = cleanText(imageAttribution);
    }

    public String getImageLicense() {
        return imageLicense;
    }

    public void setImageLicense(String imageLicense) {
        this.imageLicense = imageLicense;
    }

    public Integer getDisplayOrder() {
        return displayOrder;
    }

    public void setDisplayOrder(Integer displayOrder) {
        this.displayOrder = displayOrder;
    }

    public Integer getSelectionVersion() {
        return selectionVersion;
    }

    public void setSelectionVersion(Integer selectionVersion) {
        this.selectionVersion = selectionVersion;
    }

    // Keep provider text within the existing varchar(255) schema.
    private static String cleanText(String value) {
        return value == null ? null : value.replace(String.valueOf((char) 0), "");
    }

    private static String boundedText(String value) {
        String text = cleanText(value);
        if (text == null || text.codePointCount(0, text.length()) <= 255) {
            return text;
        }
        return text.substring(0, text.offsetByCodePoints(0, 254)) + "…";
    }

    // Never truncate URLs, telephone numbers or opening-hour expressions.
    private static String completeField(String value) {
        if (value == null) return null;
        return value.indexOf(0) >= 0 || value.codePointCount(0, value.length()) > 255
                ? "" : value;
    }
}
