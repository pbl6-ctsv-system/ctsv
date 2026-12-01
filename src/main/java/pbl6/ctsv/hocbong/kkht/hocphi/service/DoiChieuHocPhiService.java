package pbl6.ctsv.hocbong.kkht.hocphi.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import pbl6.ctsv.hocbong.kkht.hocphi.dto.HocPhiDtos.*;

/** Pure comparison using trusted context and explicit source-code mappings supplied by caller. */
public final class DoiChieuHocPhiService {
    private final ObjectMapper json;
    public DoiChieuHocPhiService(ObjectMapper json) {this.json=json.copy().findAndRegisterModules();}
    public DoiChieu doiChieu(NguCanh nguCanh,LoNguon loNguon,
            Map<String,Long> maSinhVien,Map<String,Long> maHocKy) {
        if(nguCanh==null||loNguon==null||nguCanh.dotXetId()<1||nguCanh.inputRevision()<1
                ||nguCanh.hocKyHocBongId()<1||nguCanh.hocKyNguonId()<1||blank(nguCanh.roundEtag())
                ||blank(nguCanh.phienThanhVien())||blank(loNguon.maNguon())||blank(loNguon.maProfile()))
            throw new IllegalArgumentException("Incomplete tuition comparison context/source");
        var sinhVienIds=new TreeSet<Long>();
        for(var sv:nguCanh.sinhVien())
            if(sv.id()<1||sv.chuongTrinhId()<1||!sinhVienIds.add(sv.id()))
                throw new IllegalArgumentException("Invalid/ambiguous selected student identity");
        var svMapping=mapping(maSinhVien);var kyMapping=mapping(maHocKy);
        var rows=new ArrayList<DongDoiChieu>();
        for(var row:loNguon.dong()) {
            if(row.dong()<1)throw new IllegalArgumentException("Invalid source row position");
            var errors=new ArrayList<LoiDoiChieu>();
            Long sv=blank(row.maSinhVien())?null:svMapping.get(row.maSinhVien());
            Long ky=blank(row.maHocKy())?null:kyMapping.get(row.maHocKy());
            if(blank(row.maSinhVien()))errors.add(LoiDoiChieu.MA_SINH_VIEN_TRONG);
            else if(sv==null)errors.add(LoiDoiChieu.KHONG_NHAN_DIEN_SINH_VIEN);
            else if(!sinhVienIds.contains(sv))errors.add(LoiDoiChieu.SINH_VIEN_NGOAI_PHAM_VI);
            if(blank(row.maHocKy()))errors.add(LoiDoiChieu.MA_HOC_KY_TRONG);
            else if(ky==null)errors.add(LoiDoiChieu.KHONG_NHAN_DIEN_HOC_KY);
            else if(ky!=nguCanh.hocKyNguonId())errors.add(LoiDoiChieu.HOC_KY_KHAC_NGU_CANH);
            rows.add(new DongDoiChieu(row,sv,ky,errors));
        }
        // Diagnose all resolved duplicates, including rows already outside this scope/term.
        var counts=new HashMap<SinhVienKy,Integer>();
        rows.stream().filter(r->r.sinhVienId()!=null&&r.hocKyNguonId()!=null)
            .forEach(r->counts.merge(new SinhVienKy(r.sinhVienId(),r.hocKyNguonId()),1,Integer::sum));
        var compared=new ArrayList<DongDoiChieu>();var covered=new HashSet<Long>();
        for(var row:rows){
            if(row.sinhVienId()!=null&&row.hocKyNguonId()!=null
                    &&counts.get(new SinhVienKy(row.sinhVienId(),row.hocKyNguonId()))>1){
                var errors=new ArrayList<>(row.loi());errors.add(LoiDoiChieu.TRUNG_SINH_VIEN_HOC_KY);
                row=new DongDoiChieu(row.nguon(),row.sinhVienId(),row.hocKyNguonId(),errors);
            }
            if(row.loi().isEmpty()&&row.nguon().hocPhiDaNop()!=null)covered.add(row.sinhVienId());
            compared.add(row);
        }
        var missing=sinhVienIds.stream().filter(id->!covered.contains(id)).toList();
        try {
            var digest=MessageDigest.getInstance("SHA-256");
            digest.update("ctsv.hocbong.hocphi.doi-chieu:v1|".getBytes(StandardCharsets.UTF_8));
            String revision=Base64.getUrlEncoder().withoutPadding().encodeToString(digest.digest(
                json.writeValueAsBytes(List.of(nguCanh,loNguon,svMapping,kyMapping,compared,missing))));
            return new DoiChieu(nguCanh,loNguon,compared,missing,revision);
        }catch(Exception e){throw new IllegalStateException("Cannot fingerprint tuition comparison",e);}
    }
    private record SinhVienKy(long sinhVienId,long hocKyNguonId) {}
    private static SortedMap<String,Long> mapping(Map<String,Long> source){
        if(source==null||source.entrySet().stream().anyMatch(e->blank(e.getKey())||e.getValue()==null||e.getValue()<1))
            throw new IllegalArgumentException("Invalid source identity mapping");
        return Collections.unmodifiableSortedMap(new TreeMap<>(source));
    }
    private static boolean blank(String value){return value==null||value.isBlank();}
}
