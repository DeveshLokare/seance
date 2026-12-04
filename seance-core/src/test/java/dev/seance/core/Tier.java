package dev.seance.core;

/**
 * The test tier. The Default_Tier uses the try count a property asks for; the Thorough_Tier runs every
 * property with {@link #THOROUGH_TRIES} tries. Selected by the system property {@code seance.thorough}
 * (set by {@code -Pthorough}).
 */
public enum Tier {
    DEFAULT,
    THOROUGH;

    public static final String PROPERTY = "seance.thorough";
    public static final int THOROUGH_TRIES = 100;

    /** The tier selected by the system property; an unset or non-"true" value gives the default tier. */
    public static Tier current() {
        return of(System.getProperty(PROPERTY));
    }

    /** Maps a property value to a tier: only "true" (any case) selects the Thorough_Tier. */
    public static Tier of(String value) {
        return value != null && value.trim().equalsIgnoreCase("true") ? THOROUGH : DEFAULT;
    }

    public boolean isThorough() {
        return this == THOROUGH;
    }

    /** Tries for a property that wants {@code defaultTries} in the Default_Tier. */
    public int tries(int defaultTries) {
        return isThorough() ? THOROUGH_TRIES : defaultTries;
    }
}
