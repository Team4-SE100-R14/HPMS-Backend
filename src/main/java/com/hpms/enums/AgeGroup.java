package com.hpms.enums;

/** Age bands of the reports. The use cases name no bands, so these are the hospital's reporting convention. */
public enum AgeGroup {
    UNDER_18,
    AGE_18_39,
    AGE_40_59,
    AGE_60_PLUS;

    public static AgeGroup of(int ageInYears) {
        if (ageInYears < 18) {
            return UNDER_18;
        }
        if (ageInYears < 40) {
            return AGE_18_39;
        }
        return ageInYears < 60 ? AGE_40_59 : AGE_60_PLUS;
    }
}
