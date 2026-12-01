package pbl6.ctsv.hocbong.kkht.hocphi.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import pbl6.ctsv.hocbong.kkht.hocphi.dto.HocPhiChuanBiDtos.*;
import pbl6.ctsv.hocbong.kkht.hocphi.nhapfile.HocPhiExcelDtos;

/** Pure full-roster comparison and exact tuition plan; never an eligibility/fund calculation. */
public final class HocPhiPreviewService {
    private final ObjectMapper json;private final DoiChieuHocPhiService comparison;
    public HocPhiPreviewService(ObjectMapper json){this.json=json.copy().findAndRegisterModules().enable(com.fasterxml.jackson.databind.SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);comparison=new DoiChieuHocPhiService(json);}
    public KeHoach xem(NguCanh context,HocPhiExcelDtos.KetQua file,int[] page){
        var choices=new TreeMap<Long,LuaChon>();var errors=new Errors();var all=new ArrayList<Dong>();
        long semester=Long.parseLong(context.dot().dotXet().hocKy().id());
        for(var sv:context.sinhVien()){
            var old=context.phienHocPhi().get(sv.id());
            if(old!=null){
                if(old.id()<1||old.sinhVienId()!=sv.id()||old.hocKyId()!=semester||!money(old.soTien())||old.digest()==null||!old.digest().matches("[A-Za-z0-9_-]{43}"))throw new IllegalStateException("Invalid confirmed tuition identity/value");
                choices.put(sv.id(),new LuaChon(sv.id(),old.id(),old.soTien(),old.nguon(),old.profile(),old.digest(),old.nguonJson()));
            }
        }
        if(file!=null){
            if(file.coLoi())file.dong().forEach(r->r.loi().forEach(e->errors.add(new Loi(r.soDong(),null,e.cot(),e.ma()))));
            else{
                var codes=new HashMap<String,Long>();
                for(var sv:context.sinhVien())if(sv.mssv()!=null&&!sv.mssv().isBlank()&&codes.putIfAbsent(sv.mssv(),sv.id())!=null)throw new IllegalStateException("Ambiguous academic MSSV mapping");
                var saved=context.dot().dotXet();
                var roster=context.sinhVien().stream().map(s->new pbl6.ctsv.hocbong.kkht.hocphi.dto.HocPhiDtos.SinhVien(s.id(),s.mssv(),s.chuongTrinhId())).toList();
                var basis=new pbl6.ctsv.hocbong.kkht.hocphi.dto.HocPhiDtos.NguCanh(Long.parseLong(saved.id()),context.dot().etagDotXet(),saved.inputRevision(),semester,Long.parseLong(saved.hocKyNguonId()),context.dot().phamVi().membershipRevision(),roster);
                var compared=comparison.doiChieu(basis,file.sangLoNguon(),codes,Map.of(context.maHocKy(),Long.parseLong(saved.hocKyNguonId())));
                for(int i=0;i<compared.dong().size();i++){
                    var r=compared.dong().get(i);String student=r.sinhVienId()==null?null:r.sinhVienId().toString();
                    r.loi().forEach(e->errors.add(new Loi(r.nguon().dong(),student,"file",e.name())));
                    if(!r.loi().isEmpty())continue;
                    if(!money(r.nguon().hocPhiDaNop())){errors.add(new Loi(r.nguon().dong(),student,"HocPhiDaNop","HOC_PHI_KHONG_HOP_LE"));continue;}
                    var old=choices.get(r.sinhVienId());
                    if(old!=null){if(old.soTien().compareTo(r.nguon().hocPhiDaNop())!=0)errors.add(new Loi(r.nguon().dong(),student,"HocPhiDaNop","HOC_PHI_DA_CO"));}
                    else{
                        var raw=file.dong().get(i);String provenance=encode(Map.of("fileHash",file.sha256(),"profile",file.profile(),"sheet",file.sheet(),"row",raw));
                        String digest=hash("hocbong:tuition-row:v1|"+encode(List.of(r.sinhVienId(),semester,amount(r.nguon().hocPhiDaNop()),"EXCEL_HOC_PHI",provenance)));
                        choices.put(r.sinhVienId(),new LuaChon(r.sinhVienId(),null,r.nguon().hocPhiDaNop(),"EXCEL_HOC_PHI",file.profile(),digest,provenance));
                    }
                }
            }
        }
        int missing=0;
        for(var sv:context.sinhVien().stream().sorted(Comparator.comparingLong(SinhVien::id)).toList()){
            var fee=choices.get(sv.id());if(fee==null){missing++;errors.add(new Loi(null,Long.toString(sv.id()),"paidTuition","THIEU_HOC_PHI"));}
            all.add(new Dong(Long.toString(sv.id()),sv.mssv(),Long.toString(sv.chuongTrinhId()),sv.lyDo(),fee==null||fee.phienId()==null?null:fee.phienId().toString(),fee==null?null:amount(fee.soTien()),fee==null?"MISSING":fee.phienId()==null?"EXCEL":"STORED",fee==null?List.of("THIEU_HOC_PHI"):List.of()));
        }
        var c=context.dot().dotXet();
        String semantic=hash("hocbong:prepared-input:v1|"+encode(List.of(c.id(),c.hocKy(),c.hocKyNguonId(),c.inputRevision(),context.dot().phamVi().id(),context.dot().phamVi().membershipRevision(),context.academicId(),context.academicRevision(),context.sourceRevision(),context.quyTacJson(),choices.values().stream().map(r->List.of(r.sinhVienId(),r.digest())).toList())));
        String fileHash=file==null?null:file.sha256(),profile=file==null?null:file.profile();
        String revision=hash("hocbong:tuition-preview:v1|"+encode(Arrays.asList(context.dot().etagDotXet(),semantic,fileHash,profile,new TreeMap<>(context.phienHocPhi()),errors.values,errors.count,missing)));
        int from=(int)Math.min((long)page[0]*page[1],all.size()),to=Math.min(from+page[1],all.size());
        return new KeHoach(new Preview(c.id(),context.dot().etagDotXet(),Long.toString(context.academicId()),revision,fileHash,profile,"UNCONFIGURED",all.size(),all.size()-missing,missing,errors.count,errors.count==0&&missing==0,all.subList(from,to),page[0],page[1],all.size(),errors.values,errors.count),semantic,new ArrayList<>(choices.values()));
    }
    private static boolean money(BigDecimal n){if(n==null||n.signum()<0)return false;n=n.stripTrailingZeros();return (long)n.precision()-n.scale()<=18&&n.scale()<=10;}
    private static String amount(BigDecimal n){return n.stripTrailingZeros().toPlainString();}
    private String encode(Object o){try{return json.writeValueAsString(o);}catch(Exception e){throw new IllegalStateException("Cannot encode tuition basis",e);}}
    private static String hash(String text){try{return Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));}catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
    private static final class Errors{int count;final List<Loi> values=new ArrayList<>();void add(Loi e){count++;if(values.size()<100)values.add(e);}}
}
