package com.example.travelad.service;

import java.util.Locale;
import java.util.Map;

final class AttractionWikiLanguages {

    private static final Map<String, String> LANGUAGES = Map.ofEntries(
            Map.entry("pl", "pl"),
            Map.entry("tr", "tr"),
            Map.entry("fr", "fr"),
            Map.entry("jp", "ja"),
            Map.entry("it", "it"),
            Map.entry("de", "de"),
            Map.entry("es", "es"),
            Map.entry("pt", "pt"),
            Map.entry("il", "he"),
            Map.entry("kr", "ko"),
            Map.entry("cz", "cs"),
            Map.entry("sk", "sk"),
            Map.entry("hu", "hu"),
            Map.entry("ro", "ro"),
            Map.entry("bg", "bg"),
            Map.entry("gr", "el"),
            Map.entry("nl", "nl"),
            Map.entry("be", "nl"),
            Map.entry("dk", "da"),
            Map.entry("se", "sv"),
            Map.entry("no", "no"),
            Map.entry("fi", "fi"),
            Map.entry("is", "is"),
            Map.entry("ee", "et"),
            Map.entry("lv", "lv"),
            Map.entry("lt", "lt"),
            Map.entry("ua", "uk"),
            Map.entry("ru", "ru"),
            Map.entry("hr", "hr"),
            Map.entry("si", "sl"),
            Map.entry("rs", "sr"),
            Map.entry("at", "de"),
            Map.entry("ch", "de"),
            Map.entry("br", "pt"),
            Map.entry("mx", "es"),
            Map.entry("ar", "es"),
            Map.entry("cl", "es"),
            Map.entry("co", "es"),
            Map.entry("pe", "es"),
            Map.entry("cn", "zh"),
            Map.entry("tw", "zh"),
            Map.entry("hk", "zh"),
            Map.entry("th", "th"),
            Map.entry("vn", "vi"),
            Map.entry("id", "id"),
            Map.entry("my", "ms"),
            Map.entry("in", "hi"),
            Map.entry("bd", "bn"),
            Map.entry("pk", "ur"),
            Map.entry("ir", "fa"),
            Map.entry("eg", "ar"),
            Map.entry("ma", "ar"),
            Map.entry("ae", "ar"),
            Map.entry("sa", "ar"),
            Map.entry("jo", "ar"),
            Map.entry("tn", "ar"),
            Map.entry("ge", "ka"),
            Map.entry("am", "hy"),
            Map.entry("az", "az"),
            Map.entry("kz", "kk")
    );

    private AttractionWikiLanguages() {}

    static String local(String countryCode) {
        return countryCode == null
                ? null
                : LANGUAGES.get(countryCode.toLowerCase(Locale.ROOT));
    }
}