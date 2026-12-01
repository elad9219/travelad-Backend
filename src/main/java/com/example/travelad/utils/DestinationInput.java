package com.example.travelad.utils;

import java.util.regex.Pattern;

public final class DestinationInput {
    public static final int MAX_LENGTH = 120;
    private static final String NUMBER = "[+-]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:[eE][+-]?[0-9]+)?";
    private static final Pattern COORDINATES = Pattern.compile(
            "(" + NUMBER + ")\\s*,\\s*(" + NUMBER + ")");

    private DestinationInput() {}

    public static boolean isCity(String value) {
        return validText(value)
                && value.codePoints().anyMatch(Character::isLetter)
                && !COORDINATES.matcher(value.strip()).matches();
    }

    public static boolean isWeatherLocation(String value) {
        if (!validText(value)) return false;
        var matcher = COORDINATES.matcher(value.strip());
        if (!matcher.matches()) return isCity(value);
        try {
            double lat = Double.parseDouble(matcher.group(1));
            double lng = Double.parseDouble(matcher.group(2));
            return Double.isFinite(lat) && Math.abs(lat) <= 90
                    && Double.isFinite(lng) && Math.abs(lng) <= 180;
        } catch (NumberFormatException error) {
            return false;
        }
    }

    private static boolean validText(String value) {
        return value != null && value.length() <= MAX_LENGTH
                && value.codePoints().noneMatch(code -> {
                    int type = Character.getType(code);
                    return Character.isISOControl(code)
                            || type == Character.SURROGATE
                            || (type == Character.FORMAT && code != 0x200C && code != 0x200D);
                });
    }
}
