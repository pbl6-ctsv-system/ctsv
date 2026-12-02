package pbl6.ctsv.hocbong.kkht.cauhinh.quy.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import pbl6.ctsv.hocbong.exception.HocBongFailure;

/** Exact fund arithmetic; award rounding belongs to the later award calculation. */
public final class TinhTienQuy {
    public record KetQua(BigDecimal total, BigDecimal opening, BigDecimal generated, BigDecimal budget) {}

    public static KetQua tinh(BigDecimal total, BigDecimal opening) {
        if (opening == null) throw new HocBongFailure(409, "FUND_BALANCE_MISSING");
        try {
            var t = mien(total, 35, 10);
            if (t.signum() < 0) throw new ArithmeticException();
            var o = mien(opening, 37, 12);
            var g = mien(t.multiply(new BigDecimal("0.08")), 37, 12);
            return new KetQua(t, o, g, mien(o.add(g), 38, 12));
        } catch (ArithmeticException | NullPointerException e) {
            throw new HocBongFailure(409, "FUND_AMOUNT_OUT_OF_RANGE");
        }
    }

    private static BigDecimal mien(BigDecimal value, int precision, int scale) {
        var exact = value.setScale(scale, RoundingMode.UNNECESSARY);
        if (exact.precision() > precision) throw new ArithmeticException();
        return exact;
    }
    private TinhTienQuy() {}
}
