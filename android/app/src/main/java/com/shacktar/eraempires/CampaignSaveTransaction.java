package com.shacktar.eraempires;

import java.util.function.BooleanSupplier;

final class CampaignSaveTransaction {
    private CampaignSaveTransaction() {}

    static boolean validHeader(
            int version, int supportedVersion, int year, int lastEventYear, int selected, int provinceCount,
            int actions, int missionTarget, int missions, int missionProgress, int legacy,
            int crisisTurns, int crisisSeverity
    ) {
        return version >= 0 && version <= supportedVersion
                && year >= 1444 && year <= 1_000_000
                && lastEventYear >= 1444 && lastEventYear <= year
                && selected >= 0 && selected < provinceCount
                && actions >= 0 && actions <= 3
                && missionTarget >= 1 && missionTarget <= 1000
                && missions >= 0 && missions <= 100_000
                && missionProgress >= 0 && missionProgress <= 100_000
                && legacy >= 0 && legacy <= 1_000_000_000
                && crisisTurns >= 0 && crisisTurns <= 20
                && crisisSeverity >= 0 && crisisSeverity <= 10;
    }

    static boolean validRealm(int gold, int manpower, int relation, int stability, int prestige, int weariness) {
        return gold >= 0 && gold <= 100_000_000 && manpower >= 0 && manpower <= 1_000_000
                && relation >= -100 && relation <= 100
                && stability >= 0 && stability <= 100
                && prestige >= 0 && prestige <= 100
                && weariness >= 0 && weariness <= 100;
    }

    static boolean validProvince(int owner, int realmCount, int development, int troops, int fort, int morale) {
        return owner >= -1 && owner < realmCount
                && development >= 0 && development <= 10_000
                && troops >= 0 && troops <= 100_000
                && fort >= 0 && fort <= 3
                && morale >= 20 && morale <= 100;
    }

    static RuntimeException apply(BooleanSupplier load, Runnable rollback) {
        try {
            if (load.getAsBoolean()) return null;
        } catch (RuntimeException failure) {
            rollback.run();
            return failure;
        }
        rollback.run();
        return new IllegalArgumentException("Campaign save failed validation");
    }
}
