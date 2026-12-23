package pbl6.ctsv.mghp.validator.policy;

public final class PolicyDisplayCodes {

    public static boolean valid(String value) {
        return value == null || !value.isBlank() && value.length() <= 128;
    }

    private PolicyDisplayCodes() {
    }

}
