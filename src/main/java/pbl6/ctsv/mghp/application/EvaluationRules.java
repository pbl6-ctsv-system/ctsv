package pbl6.ctsv.mghp.application;

import java.time.LocalDate;
import java.util.*;
import static pbl6.ctsv.mghp.application.IntakeProblem.*;

final class EvaluationRules {
    static final Set<String> RESULTS=Set.of("dat","khong_dat","can_xac_minh");
    static final Set<String> CRITERIA=Set.of("dat","khong_dat","can_xac_minh","chua_xet","khong_ap_dung");
    static final Set<String> EVIDENCE=Set.of("dat","khong_dat","can_xac_minh","khong_ap_dung");
    record Interval(LocalDate from,LocalDate to) {}
    /** Shared P08/EL time boundary; a new source workflow cannot widen an existing benefit rule. */
    static Interval window(String code,Map<String,Object> policy,Map<String,Object> term,Map<String,Object> process){
        boolean verified="da_doi_chieu_nguon".equals(policy.get("ruleVerificationStatus"))||"M9".equals(code)&&"quy_uoc_do_an".equals(policy.get("ruleVerificationStatus"));
        if(!"verified".equals(term.get("state"))||!"verified".equals(process.get("state"))||!verified)throw conflict("EVALUATION_NOT_READY");
        LocalDate from=(LocalDate)term.get("start"),to=(LocalDate)term.get("finish");
        if(from==null||to==null||process.get("start")==null||policy.get("effectiveFrom")==null)throw conflict("EVALUATION_NOT_READY");
        from=Collections.max(List.of(from,(LocalDate)process.get("start"),LocalDate.parse(policy.get("effectiveFrom").toString())));
        if(policy.get("effectiveUntil")!=null){var end=LocalDate.parse(policy.get("effectiveUntil").toString());if(end.isBefore(to))to=end;}
        if(process.get("finish") instanceof LocalDate end&&end.isBefore(to))to=end;
        if(from.isAfter(to))throw conflict("EVALUATION_NOT_READY");return new Interval(from,to);
    }
    static void periods(List<Interval> periods,LocalDate from,LocalDate to) {
        if(from==null||to==null||from.isAfter(to))throw conflict("EVALUATION_NOT_READY");
        LocalDate end=null;
        for(var p:periods.stream().sorted(Comparator.comparing(Interval::from)).toList()){
            if(p.from()==null||p.to()==null||p.from().isAfter(p.to())||p.from().isBefore(from)||p.to().isAfter(to)
                ||end!=null&&!p.from().isAfter(end))throw conflict("EVALUATION_NOT_READY");
            end=p.to();
        }
    }
    static boolean criterionReady(String result,String note,boolean required,boolean conditional){
        if(result==null||"chua_xet".equals(result))return !required;
        if("khong_ap_dung".equals(result)&&!conditional)return false;
        return "dat".equals(result)||note!=null&&!note.isBlank();
    }
    static boolean ageReady(String policy,LocalDate birth,LocalDate reference){
        return !"M3".equals(policy)||birth!=null&&reference!=null&&!birth.isAfter(reference);
    }
}
