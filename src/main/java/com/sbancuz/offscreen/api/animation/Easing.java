package com.sbancuz.offscreen.api.animation;

import java.util.function.DoubleUnaryOperator;

/** Standard easing families. Use in(), out() or inOut(); custom DoubleUnaryOperator curves are also accepted. */
public enum Easing implements DoubleUnaryOperator {
    /** Constant speed. */
    LINEAR,
    /** Second-degree acceleration. */
    QUAD,
    /** Third-degree acceleration. */
    CUBIC,
    /** Fourth-degree acceleration. */
    QUART,
    /** Fifth-degree acceleration. */
    QUINT,
    /** Smooth quarter-wave sine acceleration. */
    SINE,
    /** Exponential acceleration with exact endpoints. */
    EXPO,
    /** Circular acceleration. */
    CIRC,
    /** Overshoots before accelerating forward. */
    BACK,
    /** Spring-like oscillation. */
    ELASTIC,
    /** Repeated bounces. */
    BOUNCE;
    /**
     * Evaluates this easing family at normalized progress.
     *
     * @param value normalized progress
     * @return ease-in sample; endpoints are exact
     */
    @Override
    public double applyAsDouble(double value) {
        double t = Math.max(0, Math.min(1, value));
        if (t == 0 || t == 1)
            return t;
        return switch (this) {
            case LINEAR -> t;
            case QUAD -> t * t;
            case CUBIC -> t * t * t;
            case QUART -> t * t * t * t;
            case QUINT -> t * t * t * t * t;
            case SINE -> 1 - Math.cos(t * Math.PI / 2);
            case EXPO -> Math.pow(2, 10 * t - 10);
            case CIRC -> 1 - Math.sqrt(1 - t * t);
            case BACK -> 2.70158 * t * t * t - 1.70158 * t * t;
            case ELASTIC -> -Math.pow(2, 10 * t - 10) * Math.sin((t * 10 - 10.75) * 2 * Math.PI / 3);
            case BOUNCE -> 1 - bounce(1 - t);
        };
    }

    /**
     * Resolves readable standard family names without maintaining a separate provider catalog.
     *
     * @param family family name, including quadratic/exponential/circular spellings
     * @param direction in, out or inOut
     * @return normalized standard curve
     */
    public static DoubleUnaryOperator curve(String family, String direction) {
        String key = family.toUpperCase(java.util.Locale.ROOT).replace("-", "").replace("_", "");
        key = switch (key) {
            case "QUADRATIC" -> "QUAD";
            case "QUARTIC" -> "QUART";
            case "QUINTIC" -> "QUINT";
            case "EXPONENTIAL" -> "EXPO";
            case "CIRCULAR" -> "CIRC";
            case "SINUSOIDAL" -> "SINE";
            default -> key;
        };
        Easing base = valueOf(key);
        return switch (direction.toLowerCase(java.util.Locale.ROOT).replace("-", "").replace("_", "").replace("/",
                "")) {
            case "in", "easein" -> base.in();
            case "out", "easeout" -> base.out();
            case "inout", "easeinout" -> base.inOut();
            default -> throw new IllegalArgumentException("Direction must be in, out or inOut");
        };
    }

    /**
     * Returns this family's accelerating curve.
     *
     * @return this family's accelerating curve
     */
    public DoubleUnaryOperator in() {
        return this;
    }

    /**
     * Returns this family's decelerating curve.
     *
     * @return this family's decelerating curve
     */
    public DoubleUnaryOperator out() {
        return t -> 1 - applyAsDouble(1 - t);
    }

    /**
     * Returns acceleration in the first half and deceleration in the second.
     *
     * @return acceleration in the first half and deceleration in the second
     */
    public DoubleUnaryOperator inOut() {
        return t -> t < 0.5 ? applyAsDouble(t * 2) / 2 : 1 - applyAsDouble(2 - t * 2) / 2;
    }

    /**
     * Declares reflected movement within explicit bounds.
     *
     * @param t normalized progress
     * @return piecewise bounce sample
     */
    private static double bounce(double t) {
        if (t < 1 / 2.75)
            return 7.5625 * t * t;
        if (t < 2 / 2.75) {
            t -= 1.5 / 2.75;
            return 7.5625 * t * t + 0.75;
        }
        if (t < 2.5 / 2.75) {
            t -= 2.25 / 2.75;
            return 7.5625 * t * t + 0.9375;
        }
        t -= 2.625 / 2.75;
        return 7.5625 * t * t + 0.984375;
    }
}
