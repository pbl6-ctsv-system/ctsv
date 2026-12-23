package pbl6.ctsv.mghp.validator.reports;

import pbl6.ctsv.mghp.HandlerException.ReportsProblem;

public final class ReportsParameters {

    private ReportsParameters() {
    }

    public static Long id(String v, String key) {
        if (v == null)
            return null;
        try {
            if (!v.matches("[1-9][0-9]{0,18}"))
                throw new NumberFormatException();
            return Long.valueOf(v);
        }
        catch (NumberFormatException ex) {
            throw ReportsProblem.invalid(key);
        }
    }

}
