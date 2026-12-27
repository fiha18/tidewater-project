package com.tidewater.member.merge;

import java.time.Instant;

public record FieldValue<T>(T value, String source, Instant eventTime) {}
