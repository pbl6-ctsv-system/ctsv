package pbl6.ctsv.hocbong.kkht.phamvi.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.util.*;
import pbl6.ctsv.foundation.api.NhomHocBongSource;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.api.KetQuaXetHoanTatAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.hocky.service.HocKyHeThongService;
import pbl6.ctsv.hocbong.kkht.phamvi.dto.PhamViNhomDtos.*;
import pbl6.ctsv.hocbong.kkht.phamvi.entity.*;
import pbl6.ctsv.hocbong.kkht.phamvi.mapper.NhomDanhMucMapper;
import pbl6.ctsv.hocbong.kkht.phamvi.repository.PhamViRepository;
import pbl6.ctsv.hocbong.kkht.phamvi.validation.PhamViNhomValidator.*;
import pbl6.ctsv.hocbong.kkht.phamvi.validation.PhamViValidator;

/** Group catalogue/resolution and scope5 only. The round use case owns the write transaction. */
public final class PhamViNhomService {
    public record DanhMuc(String revision,List<LuaChon> items) {public DanhMuc {items=List.copyOf(items);} }
    public record DaChon(String revision,List<Nhom> groups) {public DaChon {groups=List.copyOf(groups);} }
    private final NhomHocBongSource source;
    private final HocKyHeThongService hocKy;
    private final PhamViFoundationService oldScope;
    private final KetQuaXetHoanTatAccess completed;
    private final ObjectMapper json;
    private final PhamViRepository repo;
    public PhamViNhomService(NhomHocBongSource source,HocKyHeThongService hocKy,PhamViFoundationService oldScope,KetQuaXetHoanTatAccess completed,ObjectMapper json,PhamViRepository repo) {
        this.source=source;this.hocKy=hocKy;this.oldScope=oldScope;this.completed=completed;this.json=json;this.repo=repo;
    }
    public DanhMuc khaDung(long period,Long currentRound) {
        var term=hocKy.doc(period);if(!term.selectable())throw new HocBongFailure(409,term.unavailableReason());
        Long legacyPeriod=oldScope.kyLegacy(period);
        var taken=new HashSet<>(completed.cacNhomKhoaNganhDaXetNgoaiDot(period,currentRound));
        var oldPrograms=new HashSet<Long>();
        completed.cacNhomDaXetHocKyFoundationNgoaiDot(period,currentRound).forEach(k->oldPrograms.add(k.programId()));
        if(legacyPeriod!=null)completed.cacNhomDaXet(legacyPeriod).forEach(k->oldPrograms.add(k.programId()));
        var data=source.doc(period);
        var values=new NhomDanhMucMapper().map(data).stream().map(item->{
            var g=item.group();boolean used=taken.contains(new KetQuaXetHoanTatAccess.NhomKey(Long.parseLong(g.cohortId()),Long.parseLong(g.internalMajorId())))
                ||g.programmes().stream().anyMatch(p->oldPrograms.contains(Long.parseLong(p.id())));
            return used?new LuaChon(g,false,"SCOPE_GROUP_UNAVAILABLE"):item;
        }).toList();
        return new DanhMuc(hash(List.of("hocbong:group-catalogue:1",data.revision(),values)),values);
    }
    public Catalog catalog(long period,Long cohort,Long faculty,Long major,String query,int[] page,Long currentRound) {
        var data=khaDung(period,currentRound);String q=query==null?null:query.toLowerCase(Locale.ROOT);
        var values=data.items().stream().filter(i->cohort==null||i.group().cohortId().equals(cohort.toString()))
            .filter(i->faculty==null||Objects.equals(i.group().facultyId(),faculty.toString()))
            .filter(i->major==null||i.group().internalMajorId().equals(major.toString()))
            .filter(i->q==null||match(i.group().cohortCode(),q)||match(i.group().facultyCode(),q)||match(i.group().facultyName(),q)
                ||match(i.group().internalMajorCode(),q)||match(i.group().internalMajorName(),q)).toList();
        int first=Math.min(values.size(),page[0]*page[1]);
        return new Catalog(5,data.revision(),values.subList(first,Math.min(values.size(),first+page[1])),page[0],page[1],values.size());
    }
    public DaChon xacDinh(long period,String revision,Selection selection,Long currentRound) {
        var data=khaDung(period,currentRound);
        if(!data.revision().equals(revision))throw new HocBongFailure(409,"SCOPE_SOURCE_CHANGED");
        if(selection.groups().isEmpty())throw new HocBongFailure(409,"SCOPE_EMPTY");
        if(selection.groups().size()>PhamViValidator.LIMIT||new HashSet<>(selection.groups()).size()!=selection.groups().size())throw HocBongFailure.invalid("scope");
        var index=new HashMap<Key,LuaChon>();
        for(var i:data.items())if(index.put(new Key(Long.parseLong(i.group().cohortId()),Long.parseLong(i.group().internalMajorId())),i)!=null)throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");
        var groups=selection.groups().stream().sorted(Comparator.comparingLong(Key::cohortId).thenComparingLong(Key::internalMajorId)).map(k->{
            var selected=index.get(k);if(selected==null||!selected.selectable())throw new HocBongFailure(409,"SCOPE_GROUP_UNAVAILABLE");return selected.group();
        }).toList();
        var ids=new HashSet<String>();
        for(var g:groups)for(var p:g.programmes())if(!ids.add(p.id()))throw new HocBongFailure(503,"SCOPE_SOURCE_UNAVAILABLE");
        if(ids.size()>PhamViValidator.LIMIT)throw HocBongFailure.invalid("scope");
        return new DaChon(revision,groups);
    }
    public long luu(long round,int revision,DaChon selected,HocBongAccess.Actor actor,OffsetDateTime now) {
        var header=new PhienPhamViDotXet();header.setFormatVersion((byte)5);header.setDotXetId(round);header.setRevision(revision);header.setMode("groups");
        header.setCatalogRevision(selected.revision());header.setCreatedBy(actor.userId());header.setCreatedAt(now);repo.persist(header);
        for(var g:selected.groups()) {
            var row=new NhomPhamVi();row.setFormatVersion((byte)5);row.setPhamViId(header.getId());row.setCohortId(Long.valueOf(g.cohortId()));row.setCohortCode(g.cohortCode());
            row.setMajorId(Long.valueOf(g.internalMajorId()));row.setMajorCode(g.internalMajorCode());row.setMajorName(g.internalMajorName());row.setNationalMajorId(Long.valueOf(g.nationalMajorId()));
            row.setFacultyId(Long.valueOf(g.facultyId()));row.setFacultyCode(g.facultyCode());row.setFacultyName(g.facultyName());row.setNationalMajorCode(g.nationalMajorCode());row.setNationalMajorName(g.nationalMajorName());
            row.setAdmissionYear(g.admissionYear());
            try {row.setProgrammesJson(json.writeValueAsString(g.programmes()));}catch(java.io.IOException e){throw new IllegalStateException("Cannot encode programme metadata",e);}
            repo.persist(row);
        }
        return header.getId();
    }
    public PhamVi doc(long id) {
        var header=repo.phamVi(id);if(header.getFormatVersion()!=5)throw new HocBongFailure(409,"CONTRACT_UPGRADE_REQUIRED");
        var groups=repo.cacNhomPhamVi(id).stream().map(p->{
            try{return new Nhom(p.getCohortId().toString(),p.getCohortCode(),p.getAdmissionYear(),p.getFacultyId().toString(),p.getFacultyCode(),p.getFacultyName(),
                p.getNationalMajorId().toString(),p.getNationalMajorCode(),p.getNationalMajorName(),p.getMajorId().toString(),p.getMajorCode(),p.getMajorName(),
                json.readValue(p.getProgrammesJson(),new TypeReference<List<ChuongTrinh>>(){}));}
            catch(java.io.IOException e){throw new IllegalStateException("Invalid saved programme metadata",e);}
        }).toList();
        return new PhamVi(5,Long.toString(id),header.getRevision(),"groups",header.getCatalogRevision(),null,groups,null);
    }
    private String hash(Object value){try{return Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(value)));}catch(Exception e){throw new IllegalStateException("Cannot fingerprint groups",e);}}
    private static boolean match(String value,String query){return value!=null&&value.toLowerCase(Locale.ROOT).contains(query);}
}
