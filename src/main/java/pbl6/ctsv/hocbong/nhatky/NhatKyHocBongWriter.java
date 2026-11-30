package pbl6.ctsv.hocbong.nhatky;

import pbl6.ctsv.hocbong.nhatky.entity.NhatKyHocBong;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.time.OffsetDateTime;
import java.util.UUID;

/** Synchronous audit persistence. Participates in the caller's existing JPA/JDBC transaction. */
public final class NhatKyHocBongWriter {
    public record SuKien(long nguoiDungId,Long vaiTroId,String loaiDoiTuong,long doiTuongId,
            String phamVi,String hanhDong,Object duLieuTruoc,Object duLieuSau,
            OffsetDateTime thoiDiem,UUID correlationId){}
    private final EntityManager em;
    private final ObjectMapper json;
    public NhatKyHocBongWriter(EntityManager em,ObjectMapper json){this.em=em;this.json=json;}
    public void ghi(SuKien suKien){
        var row=new NhatKyHocBong();row.setUserId(suKien.nguoiDungId());row.setRoleId(suKien.vaiTroId());
        row.setObjectType(suKien.loaiDoiTuong());row.setObjectId(suKien.doiTuongId());
        row.setPhamVi(suKien.phamVi());row.setAction(suKien.hanhDong());
        row.setOccurredAt(suKien.thoiDiem());row.setCorrelationId(suKien.correlationId());
        try{row.setBeforeData(suKien.duLieuTruoc()==null?null:json.writeValueAsString(suKien.duLieuTruoc()));row.setAfterData(json.writeValueAsString(suKien.duLieuSau()));}
        catch(Exception e){throw new IllegalStateException("Cannot encode scholarship audit",e);}
        em.persist(row);em.flush();
    }
}
