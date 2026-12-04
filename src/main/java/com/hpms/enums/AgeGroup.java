package com.hpms.enums;

/** Age bands of the reports. The use cases name no bands, so these are the hospital's reporting convention. */
public enum AgeGroup {
    UNDER_18(0, 17),
    AGE_18_39(18, 39),
    AGE_40_59(40, 59),
    AGE_60_PLUS(60, null);

    private final int minAge;
    private final Integer maxAge;

    AgeGroup(int minAge, Integer maxAge) {
        this.minAge = minAge;
        this.maxAge = maxAge;
    }

    public int minAge() {
        return minAge;
    }

    /** Oldest age of the band, in years; null when the band has no upper limit. */
    public Integer maxAge() {
        return maxAge;
    }

    public static AgeGroup of(int ageInYears) {
        for (AgeGroup group : values()) {
            if (group.maxAge == null || ageInYears <= group.maxAge) {
                return group;
            }
        }
        throw new IllegalStateException("unreachable: the last band has no upper limit");
    }
}
