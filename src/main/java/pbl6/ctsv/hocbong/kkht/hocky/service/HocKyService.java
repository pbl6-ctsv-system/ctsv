package pbl6.ctsv.hocbong.kkht.hocky.service;

import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.hocky.dto.HocKyDtos;
import pbl6.ctsv.hocbong.kkht.hocky.entity.HocKyHocBong;
import pbl6.ctsv.hocbong.kkht.hocky.repository.HocKyRepository;
import pbl6.ctsv.hocbong.kkht.hocky.validation.MaHocKyValidator;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import pbl6.ctsv.foundation.api.AcademicSemesterSource;

/** Caller owns the authenticated transaction. T01 deliberately does not load grades or finance. */
public class HocKyService {
    private static final int CANDIDATE_PAGE_SIZE=100;
    private static final ZoneId VIETNAM=ZoneId.of("Asia/Ho_Chi_Minh");
    private static final Comparator<HocKyDtos.HocKyNguonDto> DEFAULT_ORDER=
        Comparator.comparing(HocKyDtos.HocKyNguonDto::startDate).reversed()
            .thenComparing(HocKyDtos.HocKyNguonDto::academicYear,Comparator.reverseOrder())
            .thenComparing(HocKyDtos.HocKyNguonDto::semesterOrder,Comparator.reverseOrder())
            .thenComparing(HocKyDtos.HocKyNguonDto::code)
            .thenComparingLong(value->Long.parseLong(value.hocKyNguonId()));
    private final HocKyRepository repo;
    private final AcademicSemesterSource source;

    private final Clock clock;

    public HocKyService(HocKyRepository repo,AcademicSemesterSource source,Clock clock) {
        this.repo=repo; this.source=source;  this.clock=clock;
    }
    public HocKyDtos.HocKyMacDinh hocKyMacDinh() {
        var today=LocalDate.ofInstant(clock.instant(),VIETNAM);
        HocKyDtos.HocKyNguonDto best=null;
        for(int page=0;;page++) {
            var candidates=source.findStartedPage(today,page,CANDIDATE_PAGE_SIZE);
            if(candidates.items().isEmpty()) break;
            for(var candidate:sourceDtos(candidates.items())) {
                // Candidates are date-descending. Finish the whole best-date group, including page boundaries.
                if(best!=null && candidate.startDate()!=null && candidate.startDate().compareTo(best.startDate())<0)
                    return new HocKyDtos.HocKyMacDinh(best,null);
                if(candidate.selectable() && !LocalDate.parse(candidate.startDate()).isAfter(today)
                        && (best==null || DEFAULT_ORDER.compare(candidate,best)<0)) best=candidate;
            }
            if(((long)page+1)*CANDIDATE_PAGE_SIZE>=candidates.totalElements()) break;
        }
        return new HocKyDtos.HocKyMacDinh(best,best==null?"NO_ELIGIBLE_SEMESTER":null);
    }
    public HocKyDtos.HocKyNguonDto layHocKyNguon(long id) {
        var value=source.findById(id).orElseThrow(()->new HocBongFailure(404,"NOT_FOUND"));
        return sourceDto(value,assess(value));
    }
    public HocKyDtos.Page<HocKyDtos.HocKyNguonDto> timHocKyNguon(String q,int[] page) {
        var result=source.findPage(q,page[0],page[1]);
        return new HocKyDtos.Page<>(sourceDtos(result.items()),result.page(),result.size(),result.totalElements());
    }
    private List<HocKyDtos.HocKyNguonDto> sourceDtos(List<AcademicSemesterSource.Semester> values) {
        var mapped=repo.cacHocKyTheoNguon(values.stream().map(AcademicSemesterSource.Semester::id).toList());
        var periods=values.stream().flatMap(value->MaHocKyValidator.period(value.code()).stream()).toList();
        var canonical=repo.cacHocKyTheoNienKy(periods);
        return values.stream().map(value -> {
            var period=MaHocKyValidator.period(value.code()).orElse(null);
            var hocKy=mapped.get(value.id());
            if(hocKy==null&&period!=null) hocKy=canonical.get(HocKyRepository.khoaNienKy(period.academicYear(),period.semesterOrder()));
            return sourceDto(value,assess(value,period,hocKy));
        }).toList();
    }
    private record Assessment(MaHocKyValidator.Period period,HocKyHocBong hocKy,String reason) {}

    private Assessment assess(AcademicSemesterSource.Semester value) {
        var period=MaHocKyValidator.period(value.code()).orElse(null);
        var alias=repo.anhXaTheoNguon(value.id());
        HocKyHocBong hocKy=alias.map(m->repo.hocKy(m.getHocKyId())).orElseGet(() ->
            period==null?null:repo.hocKyTheoNienKy(period.academicYear(),period.semesterOrder()).orElse(null));
        return assess(value,period,hocKy);
    }
    private Assessment assess(AcademicSemesterSource.Semester value,MaHocKyValidator.Period period,HocKyHocBong hocKy) {
        String reason=null;
        if(!value.present()) reason="SOURCE_NOT_PRESENT";
        else if(period!=null&&period.summer()) reason="SUMMER_MERGED_INTO_SEMESTER_2";
        else if(value.startDate()==null || value.endDate()!=null && value.startDate().isAfter(value.endDate()))
            reason="SOURCE_DATES_UNVERIFIED";
        else if(period==null) reason="SEMESTER_MAPPING_REQUIRED";
        else if(hocKy!=null && (!period.academicYear().equals(hocKy.getAcademicYear())
                || period.semesterOrder()!=hocKy.getSemesterOrder()
                || !value.startDate().equals(hocKy.getStartDate())))
            reason="SEMESTER_MAPPING_CONFLICT";
        return new Assessment(period,hocKy,reason);
    }
    private HocKyDtos.HocKyNguonDto sourceDto(AcademicSemesterSource.Semester value,Assessment a) {
        return new HocKyDtos.HocKyNguonDto(Long.toString(value.id()),value.code(),value.name(),
            a.period()==null?null:a.period().academicYear(),a.period()==null?null:a.period().semesterOrder(),
            value.startDate()==null?null:value.startDate().toString(),value.endDate()==null?null:value.endDate().toString(),
            a.hocKy()==null?null:a.hocKy().getId().toString(),a.reason()==null,a.reason());
    }

    public Optional<Long> periodId(long sourceId){var alias=repo.anhXaTheoNguon(sourceId);if(alias.isPresent())return Optional.of(alias.get().getHocKyId());return source.findById(sourceId).flatMap(s->MaHocKyValidator.period(s.code())).flatMap(p->repo.hocKyTheoNienKy(p.academicYear(),p.semesterOrder())).map(HocKyHocBong::getId);}
    public HocKyDtos.HocKyNguonDto yeuCauHocKyKhaDung(long id) {
        var hocKy=layHocKyNguon(id);
        if(!hocKy.selectable()) {
            String reason=hocKy.unavailableReason();
            throw new HocBongFailure(409,Set.of("SEMESTER_MAPPING_REQUIRED","SEMESTER_MAPPING_CONFLICT").contains(reason)?reason:"SOURCE_SEMESTER_UNAVAILABLE");
        }
        return hocKy;
    }
}
