package pbl6.ctsv.hocbong.kkht.hocky.validation;

import java.util.Optional;
public final class MaHocKyValidator {
    public record Period(String academicYear,int semesterOrder,boolean summer){}
    public static Optional<Period> period(String code) {
        if(code==null || !code.matches("[0-9]{2}(10|20|21)")) return Optional.empty();
        int year=2000+Integer.parseInt(code.substring(0,2));
        return Optional.of(new Period(year+"-"+(year+1),code.endsWith("10")?1:2,code.endsWith("21")));
    }
    private MaHocKyValidator(){}
}
