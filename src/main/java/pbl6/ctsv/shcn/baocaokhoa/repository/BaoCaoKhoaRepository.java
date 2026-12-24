package pbl6.ctsv.shcn.baocaokhoa.repository;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.persistence.EntityManager;
import java.time.*;
import pbl6.ctsv.shcn.shared.access.ShcnRecommendationAccess;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shcn.baocaokhoa.dto.BaoCaoKhoaDtos.*;
import pbl6.ctsv.shcn.baocaokhoa.entity.BaoCaoKhoa;
import pbl6.ctsv.shcn.baocaokhoa.exception.BaoCaoKhoaFailure;
import pbl6.ctsv.shcn.baocaokhoa.service.BaoCaoKhoaSnapshot.Source;
import pbl6.ctsv.shcn.bienbanlop.repository.BienBanLopRepository;
import static pbl6.ctsv.shcn.baocaokhoa.dto.BaoCaoKhoaDtos.*;

/** Owned Entity reads/inserts, SQL Server locks/CAS, and read-only cross-module projections. */
public class BaoCaoKhoaRepository {
    private final EntityManager em;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final BienBanLopRepository minutes;
    private final pbl6.ctsv.shcn.shared.access.ShcnFacultyAccess facultyAccess;
    private final ShcnRecommendationAccess recommendations;
    public BaoCaoKhoaRepository(EntityManager em,JdbcTemplate jdbc,ObjectMapper json,BienBanLopRepository minutes,ShcnRecommendationAccess recommendations,pbl6.ctsv.shcn.shared.access.ShcnFacultyAccess facultyAccess) {this.facultyAccess=facultyAccess;
        this.recommendations=recommendations;
        this.em=em;this.jdbc=jdbc;this.json=json;this.minutes=minutes;
    }
    private static void tx() {
        if(!TransactionSynchronizationManager.isActualTransactionActive()) throw new IllegalStateException("Faculty reports require a transaction");
    }
    public Permissions permissions(FoundationAccess.Identity actor) {
        tx();boolean head=!headScopes(actor).isEmpty();
        record Grant(String role,String permission,boolean global) {}
        var grants=jdbc.query("""
            SELECT r.ma,c.MaChucNang,CASE WHEN p.don_vi_id IS NULL THEN 1 ELSE 0 END global_scope
            FROM dbo.phan_quyen_nguoi_dung p WITH(HOLDLOCK)
            JOIN dbo.vai_tro r WITH(HOLDLOCK) ON r.id=p.vai_tro_id AND r.dang_hoat_dong=1
            JOIN dbo.VaiTro ar WITH(HOLDLOCK) ON ar.MaVaiTro=r.ma COLLATE Latin1_General_100_BIN2 AND ar.TrangThai=1
            JOIN dbo.TaiKhoan_VaiTro av WITH(HOLDLOCK) ON av.VaiTroID=ar.ID AND av.TaiKhoanID=?
            JOIN dbo.VaiTro_ChucNang vc WITH(HOLDLOCK) ON vc.VaiTroID=ar.ID
            JOIN dbo.ChucNang c WITH(HOLDLOCK) ON c.ID=vc.ChucNangID AND c.TrangThai=1
            WHERE p.nguoi_dung_id=? AND p.ma_phan_he=N'SHCN'
              AND (p.hieu_luc_tu IS NULL OR p.hieu_luc_tu<=TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'))
              AND (p.hieu_luc_den IS NULL OR p.hieu_luc_den>TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'))
            """,(r,n)->new Grant(r.getString(1),r.getString(2),r.getBoolean(3)),
            actor.principal().accountId().toString(),actor.userId());
        boolean read=false,prepare=false;
        for(var grant:grants) {
            boolean faculty=!grant.global() && Set.of("shcn_thu_ky_khoa").contains(grant.role());
            if(READ.equals(grant.permission()) && faculty) read=true;
            if(PREPARE.equals(grant.permission()) && !grant.global() && "shcn_thu_ky_khoa".equals(grant.role())) prepare=true;
        }
        boolean specialist=recommendations.allowed(actor.userId());
        return new Permissions(read||specialist||head,prepare,specialist);
    }
    public Set<String> headScopes(FoundationAccess.Identity actor){return facultyAccess.reportScopes(actor.userId());}
    /** Binds PREPARE to the secretary's own grant, preventing a union with another role's scope. */
    public Set<String> secretaryScopes(FoundationAccess.Identity actor,long source) {
        tx();return Set.copyOf(jdbc.query("""
            WITH roots AS (
                SELECT DISTINCT p.don_vi_id,p.bao_gom_don_vi_con
                FROM dbo.phan_quyen_nguoi_dung p WITH(HOLDLOCK)
                JOIN dbo.vai_tro r WITH(HOLDLOCK) ON r.id=p.vai_tro_id AND r.dang_hoat_dong=1
                JOIN dbo.VaiTro ar WITH(HOLDLOCK) ON ar.MaVaiTro=r.ma COLLATE Latin1_General_100_BIN2 AND ar.TrangThai=1
                JOIN dbo.TaiKhoan_VaiTro av WITH(HOLDLOCK) ON av.VaiTroID=ar.ID AND av.TaiKhoanID=?
                JOIN dbo.VaiTro_ChucNang vc WITH(HOLDLOCK) ON vc.VaiTroID=ar.ID
                JOIN dbo.ChucNang c WITH(HOLDLOCK) ON c.ID=vc.ChucNangID AND c.TrangThai=1
                WHERE p.nguoi_dung_id=? AND p.ma_phan_he=N'SHCN' AND p.don_vi_id IS NOT NULL
                  AND r.ma=N'shcn_thu_ky_khoa' COLLATE Latin1_General_100_BIN2
                  AND c.MaChucNang=? COLLATE Latin1_General_100_BIN2
                  AND (p.hieu_luc_tu IS NULL OR p.hieu_luc_tu<=TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'))
                  AND (p.hieu_luc_den IS NULL OR p.hieu_luc_den>TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'))
            ), scope_tree AS (
                SELECT f.id,f.ma,roots.bao_gom_don_vi_con,
                    CAST('/'+CONVERT(varchar(20),f.id)+'/' AS varchar(max)) visited
                FROM roots JOIN dbo.don_vi f WITH(HOLDLOCK) ON f.id=roots.don_vi_id
                WHERE f.he_thong_nguon_id=? AND f.dang_hien_dien_nguon=1
                UNION ALL
                SELECT f.id,f.ma,parent.bao_gom_don_vi_con,
                    CAST(parent.visited+CONVERT(varchar(20),f.id)+'/' AS varchar(max))
                FROM scope_tree parent JOIN dbo.don_vi f WITH(HOLDLOCK) ON f.don_vi_cha_id=parent.id
                WHERE parent.bao_gom_don_vi_con=1 AND f.he_thong_nguon_id=? AND f.dang_hien_dien_nguon=1
                  AND CHARINDEX('/'+CONVERT(varchar(20),f.id)+'/',parent.visited)=0
            ) SELECT DISTINCT ma FROM scope_tree OPTION(MAXRECURSION 0)
            """,(r,n)->r.getString(1),actor.principal().accountId().toString(),actor.userId(),PREPARE,source,source));
    }
    /** Published report choices only; never exposes class rows or draft report existence. */
    public List<ReportContext> contexts(long source,Set<String> faculties,boolean specialist) {
        tx();if(faculties.isEmpty()&&!specialist)return List.of();
        return jdbc.query("""
            SELECT DISTINCT d.id,d.ten_dot,f.ma,f.ten
            FROM shcn.shcn_dot_sinh_hoat d WITH(HOLDLOCK)
            JOIN dbo.hoc_ky h WITH(HOLDLOCK) ON h.ma=d.ma_hoc_ky COLLATE Latin1_General_100_BIN2
                AND h.he_thong_nguon_id=? AND h.dang_hien_dien_nguon=1
            JOIN dbo.don_vi f WITH(HOLDLOCK) ON f.he_thong_nguon_id=? AND f.dang_hien_dien_nguon=1
            WHERE d.trang_thai='DA_PHAT_HANH'
                AND EXISTS(SELECT 1 FROM shcn.shcn_lich_hop_lop l WITH(HOLDLOCK)
                    WHERE l.ma_dot=d.id AND l.ma_khoa=f.ma COLLATE Latin1_General_100_BIN2)
                AND (EXISTS(SELECT 1 FROM OPENJSON(?) scope WHERE scope.[value]=f.ma COLLATE Latin1_General_100_BIN2)
                    OR (?=1 AND EXISTS(SELECT 1 FROM shcn.shcn_bao_cao_khoa b WITH(HOLDLOCK)
                        WHERE b.ma_dot=d.id AND b.ma_khoa=f.ma COLLATE Latin1_General_100_BIN2 AND b.trang_thai='HOAN_TAT_DA_GUI_CTSV')))
            ORDER BY d.id DESC,f.ma
            """,(r,n)->new ReportContext(Long.toString(r.getLong(1)),r.getString(2),r.getString(3),r.getString(4)),source,source,encode(faculties),specialist);
    }
    public Context context(long source,long dot,String faculty) {
        tx();
        var rows=jdbc.query("""
            SELECT d.id,d.trang_thai,d.ten_dot,d.ma_hoc_ky,h.ten ten_hoc_ky,h.nam_hoc_nguon,f.ma,f.ten ten_khoa,
                (SELECT COUNT(*) FROM shcn.shcn_dot_sinh_hoat d2 WITH(HOLDLOCK)
                 WHERE d2.ma_hoc_ky=d.ma_hoc_ky AND d2.id<=d.id) lan_sinh_hoat_mac_dinh
            FROM shcn.shcn_dot_sinh_hoat d WITH(HOLDLOCK)
            JOIN dbo.hoc_ky h WITH(HOLDLOCK) ON h.ma=d.ma_hoc_ky COLLATE Latin1_General_100_BIN2
                AND h.he_thong_nguon_id=? AND h.dang_hien_dien_nguon=1
            JOIN dbo.don_vi f WITH(HOLDLOCK) ON f.ma=? COLLATE Latin1_General_100_BIN2
                AND f.he_thong_nguon_id=? AND f.dang_hien_dien_nguon=1
            WHERE d.id=?
            """,(r,n)->new Context(r.getLong(1),r.getString(2),r.getString(3),r.getString(4),
                r.getString(5),r.getString(6),r.getString(7),r.getString(8),r.getInt(9)),source,faculty,source,dot);
        if(rows.size()>1) throw BaoCaoKhoaFailure.unavailable();
        return rows.isEmpty()?null:rows.getFirst();
    }
    public List<Source> sources(long source,long dot,String faculty,boolean lock) {
        tx();
        if(lock) {
            em.flush();
            jdbc.query("SELECT id FROM shcn.shcn_lich_hop_lop WITH(UPDLOCK,HOLDLOCK) WHERE ma_dot=? AND ma_khoa=? COLLATE Latin1_General_100_BIN2 ORDER BY id",
                (r,n)->r.getLong(1),dot,faculty);
        }
        var rows=jdbc.query("""
            SELECT l.id,l.ma_lop,c.ten,l.hinh_thuc,l.ngay_hop,l.tiet_dau,l.tiet_cuoi,l.ma_phong
            FROM shcn.shcn_lich_hop_lop l WITH(HOLDLOCK)
            LEFT JOIN dbo.lop_sinh_hoat c WITH(HOLDLOCK) ON c.ma=l.ma_lop COLLATE Latin1_General_100_BIN2
                AND c.he_thong_nguon_id=? AND c.dang_hien_dien_nguon=1
            WHERE l.ma_dot=? AND l.ma_khoa=? COLLATE Latin1_General_100_BIN2
            ORDER BY l.ma_lop COLLATE Latin1_General_100_BIN2,l.id
            """,(r,n)->new Source(r.getLong(1),r.getString(2),r.getString(4),r.getObject(5,LocalDate.class),
                r.getObject(6,Integer.class),r.getObject(7,Integer.class),r.getString(8),null,"CHUA_LAP",null,null,null,
                json.createObjectNode().put("tenLop",r.getString(3)),null),source,dot,faculty);
        var result=new ArrayList<Source>();
        for(var row:rows) {
            var b=minutes.find(row.lichHopId(),false);
            if(b==null) result.add(row);
            else {
                if(!b.getMaDot().equals(dot) || !b.getMaKhoa().equals(faculty)) throw BaoCaoKhoaFailure.unavailable();
                result.add(new Source(row.lichHopId(),row.maLop(),row.hinhThuc(),row.ngayHop(),row.tietDau(),row.tietCuoi(),
                    row.maPhong(),b.getId(),b.getTrangThai(),b.getTongSoSv(),b.getSoSvCoMat(),b.getSoSvVangMat(),
                    object(b.getThongTinChot()),b.getMaHoSoTaiLieu()));
            }
        }
        return List.copyOf(result);
    }
    public BaoCaoKhoa find(long id,boolean lock) {
        tx();
        if(lock) {
            em.flush();jdbc.query("SELECT id FROM shcn.shcn_bao_cao_khoa WITH(UPDLOCK,HOLDLOCK) WHERE id=?",(r,n)->r.getLong(1),id);em.clear();
        }
        return em.find(BaoCaoKhoa.class,id);
    }
    public BaoCaoKhoa find(long dot,String faculty,boolean lock) {
        tx();
        if(lock) {
            em.flush();jdbc.query("SELECT id FROM shcn.shcn_bao_cao_khoa WITH(UPDLOCK,HOLDLOCK) WHERE ma_dot=? AND ma_khoa=? COLLATE Latin1_General_100_BIN2",
                (r,n)->r.getLong(1),dot,faculty);em.clear();
        }
        var rows=em.createQuery("select b from BaoCaoKhoa b where b.maDot=:dot and b.maKhoa=:faculty",BaoCaoKhoa.class)
            .setParameter("dot",dot).setParameter("faculty",faculty).getResultList();
        if(rows.size()>1) throw BaoCaoKhoaFailure.unavailable();
        return rows.isEmpty()?null:rows.getFirst();
    }
    public long create(Context c,String secretary,ObjectNode summary,OffsetDateTime now) {
        tx();var row=BaoCaoKhoa.draft(c.dotId(),c.maKhoa(),secretary,encode(summary),encode(MucIi.empty()),now);
        em.persist(row);em.flush();long id=row.getId();em.clear();return id;
    }
    public void update(long id,byte[] version,MucIi content,OffsetDateTime now) {
        tx();em.flush();
        int changed=jdbc.update("UPDATE shcn.shcn_bao_cao_khoa SET muc_ii_noi_dung=?,ngay_cap_nhat=? WHERE id=? AND phien_ban_ghi=? AND trang_thai='DANG_SOAN'",
            encode(content),now,id,version);
        if(changed!=1) throw new BaoCaoKhoaFailure(409,"VERSION_CONFLICT");em.clear();
    }
    public void touch(long id,byte[] version,OffsetDateTime now) {
        tx();em.flush();
        int changed=jdbc.update("UPDATE shcn.shcn_bao_cao_khoa SET ngay_cap_nhat=? WHERE id=? AND phien_ban_ghi=? AND trang_thai='DANG_SOAN'",now,id,version);
        if(changed!=1) throw new BaoCaoKhoaFailure(409,"VERSION_CONFLICT");em.clear();
    }
    public List<Original> originals(long dot,String faculty) {
        tx();return jdbc.query("""
            SELECT k.id,k.ma_bien_ban,l.ma_lop,JSON_VALUE(b.thong_tin_chot,'$.tenLop') ten_lop,
                   k.loai_nguoi_de_xuat,k.noi_dung,k.duoc_chon_gui_ctsv
            FROM shcn.shcn_kien_nghi k WITH(HOLDLOCK)
            JOIN shcn.shcn_bien_ban_lop b WITH(HOLDLOCK) ON b.id=k.ma_bien_ban AND b.ma_dot=k.ma_dot AND b.ma_khoa=k.ma_khoa
            JOIN shcn.shcn_lich_hop_lop l WITH(HOLDLOCK) ON l.id=b.ma_lich_hop AND l.ma_dot=k.ma_dot AND l.ma_khoa=k.ma_khoa
            WHERE k.ma_dot=? AND k.ma_khoa=? COLLATE Latin1_General_100_BIN2 AND k.loai_ban_ghi='GOC'
            ORDER BY l.ma_lop COLLATE Latin1_General_100_BIN2,k.id
            """,(r,n)->new Original(Long.toString(r.getLong(1)),Long.toString(r.getLong(2)),r.getString(3),r.getString(4),
                r.getString(5),r.getString(6),r.getBoolean(7)),dot,faculty);
    }
    public void select(long dot,String faculty,Selection item,long actor,OffsetDateTime now) {
        tx();em.flush();
        int changed=jdbc.update("""
            UPDATE shcn.shcn_kien_nghi SET duoc_chon_gui_ctsv=?,ma_nguoi_cap_nhat=?,ngay_cap_nhat=?
            WHERE id=? AND ma_dot=? AND ma_khoa=? COLLATE Latin1_General_100_BIN2 AND loai_ban_ghi='GOC'
            """,item.duocChonGuiCtsv(),Long.toString(actor),now,item.kienNghiId(),dot,faculty);
        if(changed!=1) throw new BaoCaoKhoaFailure(404,"NOT_FOUND");em.clear();
    }
    /** Caller holds the draft report lock; V80 forbids changing this selection after first consent. */
    public void forwardAllOriginals(long dot,String faculty,long actor,OffsetDateTime now) {
        tx();em.flush();
        jdbc.update("""
            UPDATE k SET duoc_chon_gui_ctsv=1,ma_nguoi_cap_nhat=?,ngay_cap_nhat=?
            FROM shcn.shcn_kien_nghi k
            JOIN shcn.shcn_bien_ban_lop b WITH(HOLDLOCK) ON b.id=k.ma_bien_ban AND b.ma_dot=k.ma_dot AND b.ma_khoa=k.ma_khoa
            WHERE k.ma_dot=? AND k.ma_khoa=? COLLATE Latin1_General_100_BIN2
                AND k.loai_ban_ghi='GOC' AND b.trang_thai='HOAN_TAT' AND k.duoc_chon_gui_ctsv=0
            """,Long.toString(actor),now,dot,faculty);
        em.clear();
    }
    public void audit(long user,long id,String action) {
        tx();jdbc.update("""
            INSERT dbo.nhat_ky_thao_tac(su_kien_id,loai_chu_the_thao_tac,nguoi_dung_id,hanh_dong,loai_doi_tuong,doi_tuong_id,thoi_diem_tao)
            VALUES(?,N'user',?,?,N'shcn_bao_cao_khoa',?,TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'))
            """,UUID.randomUUID().toString(),user,action,Long.toString(id));
    }
    public ObjectNode object(String value) {
        try { var node=json.readTree(value);if(node==null || !node.isObject()) throw BaoCaoKhoaFailure.unavailable();return (ObjectNode)node; }
        catch(java.io.IOException e) { throw BaoCaoKhoaFailure.unavailable(); }
    }
    public MucIi content(String value) {
        try { return json.treeToValue(object(value),MucIi.class); }
        catch(java.io.IOException e) { throw BaoCaoKhoaFailure.unavailable(); }
    }
    private String encode(Object value) {
        try { return json.writeValueAsString(value); } catch(java.io.IOException e) { throw BaoCaoKhoaFailure.unavailable(); }
    }
}
