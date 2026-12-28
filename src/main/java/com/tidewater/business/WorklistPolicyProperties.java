package com.tidewater.business;

import java.util.Collections;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("app.policy")
public record WorklistPolicyProperties(
        @DefaultValue("provisional-v1") String version,
        @DefaultValue("100") int riskWeight,
        @DefaultValue("10") int gapWeight,
        @DefaultValue("30") int neverContactedPoints,
        NavigableMap<Long, Integer> recencyPoints) {

    public WorklistPolicyProperties {
        // Keys are inclusive lower bounds in UTC calendar days since contact.
        var bands = recencyPoints == null
                ? new TreeMap<>(Map.of(0L, 0, 8L, 5, 31L, 15, 61L, 20, 91L, 25))
                : new TreeMap<>(recencyPoints);
        if (bands.isEmpty() || bands.firstKey() != 0L) {
            throw new IllegalArgumentException("Recency bands must start at day zero");
        }
        recencyPoints = Collections.unmodifiableNavigableMap(bands);
    }
}
