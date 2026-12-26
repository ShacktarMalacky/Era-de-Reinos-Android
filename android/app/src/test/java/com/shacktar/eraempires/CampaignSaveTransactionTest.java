package com.shacktar.eraempires;

public final class CampaignSaveTransactionTest {
    public static void main(String[] args) {
        successfulLoadKeepsNewState();
        invalidLoadRestoresPreviousState();
        failedLoadRestoresPreviousState();
        acceptsPreviousSchemaAndRejectsFutureSchema();
        validatesRealmAndProvinceRanges();
        System.out.println("Campaign save recovery tests passed (5 groups).");
    }

    private static void successfulLoadKeepsNewState() {
        int[] state = {1};
        RuntimeException failure = CampaignSaveTransaction.apply(
                () -> { state[0] = 2; return true; },
                () -> state[0] = 1
        );
        require(failure == null, "A valid load should succeed");
        require(state[0] == 2, "A valid load should keep the loaded state");
    }

    private static void invalidLoadRestoresPreviousState() {
        int[] state = {1};
        RuntimeException failure = CampaignSaveTransaction.apply(
                () -> { state[0] = 2; return false; },
                () -> state[0] = 1
        );
        require(failure instanceof IllegalArgumentException, "Invalid saves should return a validation error");
        require(state[0] == 1, "Invalid saves should restore the previous state");
    }

    private static void failedLoadRestoresPreviousState() {
        int[] state = {1};
        IllegalStateException expected = new IllegalStateException("parse failure");
        RuntimeException failure = CampaignSaveTransaction.apply(
                () -> { state[0] = 2; throw expected; },
                () -> state[0] = 1
        );
        require(failure == expected, "The original load failure should be preserved");
        require(state[0] == 1, "Failed loads should restore the previous state");
    }

    private static void acceptsPreviousSchemaAndRejectsFutureSchema() {
        require(CampaignSaveTransaction.validHeader(0, 1, 1444, 1444, 5, 16, 3, 6, 0, 3, 0, 0, 0),
                "Unversioned legacy saves should remain supported");
        require(!CampaignSaveTransaction.validHeader(2, 1, 1444, 1444, 5, 16, 3, 6, 0, 3, 0, 0, 0),
                "Saves from a future schema should be rejected");
        require(!CampaignSaveTransaction.validHeader(1, 1, 1444, 1444, 16, 16, 3, 6, 0, 3, 0, 0, 0),
                "Out-of-range province selection should be rejected");
        require(!CampaignSaveTransaction.validHeader(1, 1, 1444, 1445, 5, 16, 3, 6, 0, 3, 0, 0, 0),
                "Events cannot be dated in the future");
    }

    private static void validatesRealmAndProvinceRanges() {
        require(CampaignSaveTransaction.validRealm(50, 20, -100, 70, 10, 0), "Valid realm state should pass");
        require(!CampaignSaveTransaction.validRealm(-1, 20, 0, 70, 10, 0), "Negative gold should be rejected");
        require(CampaignSaveTransaction.validProvince(0, 6, 6, 101, 3, 70),
                "Legacy development and army sizes should survive migration");
        require(!CampaignSaveTransaction.validProvince(6, 6, 1, 20, 0, 70), "Unknown province owner should be rejected");
        require(!CampaignSaveTransaction.validProvince(0, 6, 10_001, 20, 0, 70), "Impossible development should be rejected");
        require(!CampaignSaveTransaction.validProvince(0, 6, 1, 100_001, 0, 70), "Impossible army size should be rejected");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
