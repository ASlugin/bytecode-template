package org.example.model;

public record AbcMetrics(
    long a,
    long b,
    long c
) {

    public static final AbcMetrics ZERO = new AbcMetrics(0, 0, 0);

    public AbcMetrics plus(AbcMetrics other) {
        return new AbcMetrics(
            a + other.a,
            b + other.b,
            c + other.c
        );
    }

    public double value() {
        return Math.hypot(Math.hypot(a, b), c);
    }
}
