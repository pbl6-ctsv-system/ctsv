package pbl6.ctsv.hocbong.kkht.kysobienban;

import jakarta.persistence.EntityManager;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.kiemtra.entity.KiemTraKetQua;
import static pbl6.ctsv.hocbong.kkht.kysobienban.KyBienBanState.*;

/** HB business projections over the shared signing ledger. Every write is in the caller transaction. */
public class KyBienBanRepository {
    protected final EntityManager em;
    protected final JdbcTemplate jdbc;
    final KyHoSoPlan plan;
    private final pbl6.ctsv.hocbong.kkht.hocky.service.HocKyHeThongService semesters;
    public KyBienBanRepository(EntityManager em,JdbcTemplate jdbc) { this(em,jdbc,KyHoSoPlan.MINUTES); }
    public KyBienBanRepository(EntityManager em,JdbcTemplate jdbc,KyHoSoPlan plan) { this(em,jdbc,plan,null); }
    public KyBienBanRepository(EntityManager em,JdbcTemplate jdbc,KyHoSoPlan plan,pbl6.ctsv.hocbong.kkht.hocky.service.HocKyHeThongService semesters) { this.em=em;this.jdbc=jdbc;this.plan=plan;this.semesters=semesters; }
    public KyHoSoPlan plan(){return plan;}
    private void tx() { if(!TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("Signing requires caller transaction"); }
    /** Neutral dossier identity lets TT bind a real Council revision without fabricating a KKHT review. */
    public record Context(long id,long round,long revision,long sender,Long reviewer,byte[] version) {}
    public record Source(KiemTraKetQua review,long run,String name,long file,Context context) {
        public Source(KiemTraKetQua review,long run,String name,long file){this(review,run,name,file,new Context(review.getId(),review.getDotXetId(),review.getPhienId(),review.getNguoiGuiId(),review.getNguoiKiemTraId(),review.getPhienBan()));}
        public Source(Context context,long run,String name,long file){this(null,run,name,file,context);}
    }
    private static final String FROM=" from KiemTraKetQua r,PhienKetQuaHoiDong h,DotXet d,PhienBanVanBanHocBong v where r.phienId=h.id and r.dotXetId=d.id and r.phienVanBanId=v.id and r.trangThai='confirmed'";
    private static final String SELECT="select r,h.lanXetId,d.name,v.tepId";
    public Source source(long review) {
        tx();var source=em.createQuery(SELECT+FROM+" and r.id=:id",Object[].class).setParameter("id",review).getResultStream()
            .map(KyBienBanRepository::source).findFirst().orElseThrow(()->new HocBongFailure(404,"NOT_FOUND"));
        if(plan==KyHoSoPlan.MINUTES)return source;
        var ids=jdbc.queryForList("SELECT TOP(1) p.tep_goc_id FROM dbo.hb_tai_lieu_nghiep_vu h JOIN dbo.phien_ban_van_ban p ON p.van_ban_id=h.van_ban_id WHERE h.phien_ket_qua_id=? AND h.loai_tai_lieu=N'DANH_SACH_KET_QUA' AND h.loai_pham_vi=N'round' ORDER BY p.so_phien_ban DESC",Long.class,source.review().getPhienId());
        return new Source(source.review(),source.run(),source.name(),ids.isEmpty()?0:ids.getFirst());
    }
    private static Source source(Object[] row) { return new Source((KiemTraKetQua)row[0],(Long)row[1],(String)row[2],(Long)row[3]); }
    public static final String ADAPTER="ctsv-hocbong-minutes-v1";
    private static final String VISIBLE="""
        FROM dbo.hb_kiem_tra_ket_qua r WHERE r.trang_thai='confirmed' AND
        ((?=1 AND r.nguoi_gui_id=?) OR (?=1 AND r.nguoi_kiem_tra_id=?) OR (?=1 AND EXISTS(
          SELECT 1 FROM dbo.yeu_cau_ky q JOIN dbo.buoc_ky b ON b.yeu_cau_ky_id=q.id AND b.thu_tu_ky=2 AND b.trang_thai='completed'
          JOIN dbo.buoc_ky p ON p.yeu_cau_ky_id=q.id AND p.thu_tu_ky=3
          WHERE q.phien_ban_van_ban_id=r.phien_van_ban_id AND q.phien_ban_adapter='ctsv-hocbong-minutes-v1'
            AND (p.nguoi_dung_noi_bo_id IS NULL OR p.nguoi_dung_noi_bo_id=?))))
        """;
    public List<Source> list(KyBienBanAccess.Actor actor,int[] page) {
        tx();var ids=jdbc.queryForList("SELECT r.id "+visibleSql()+" ORDER BY r.id DESC OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",Long.class,
            actor.cv()!=null,actor.user(),actor.pp()!=null,actor.user(),actor.pht()!=null,actor.user(),Math.multiplyExact(page[0],page[1]),page[1]);
        return pageSources(ids);
    }
    protected List<Source> pageSources(List<Long> ids){
        if(ids.isEmpty())return List.of();
        String projection="select r.id,r.dotXetId,r.phienId,r.nguoiGuiId,r.nguoiKiemTraId,r.phienBan,h.lanXetId,d.name";
        var rows=em.createQuery(projection+FROM+" and r.id in :ids order by r.id desc",Object[].class)
            .setParameter("ids",ids).getResultList().stream().map(r->new Source(
                new Context((Long)r[0],(Long)r[1],(Long)r[2],(Long)r[3],(Long)r[4],(byte[])r[5]),(Long)r[6],(String)r[7],0)).toList();
        if(rows.size()!=ids.size())throw new HocBongFailure(404,"NOT_FOUND");
        return rows;
    }

    // Only the access and status fields are needed. Never materialize receipts or signing geometry here.
    Map<Long,List<Step>> pageSteps(List<Source> sources){
        tx();var result=new HashMap<Long,List<Step>>();
        if(sources.isEmpty())return result;
        var ids=sources.stream().map(x->x.context().id()).toList();
        String requests=requestSql().replace("SELECT q.*,r.id review","SELECT q.id request_id,r.id root_id");
        String sql="""
            SELECT r.root_id,r.request_id,b.thu_tu_ky,b.trang_thai,b.nguoi_dung_noi_bo_id,a.ma_loi
            FROM (
            """+requests+"""
            ) r JOIN OPENJSON(?) WITH(id bigint '$') i ON i.id=r.root_id
            LEFT JOIN dbo.buoc_ky b ON b.yeu_cau_ky_id=r.request_id
            OUTER APPLY(SELECT TOP(1) a.ma_loi FROM dbo.lan_goi_dich_vu_ky a
              WHERE a.buoc_ky_id=b.id AND a.yeu_cau_ky_id=r.request_id AND a.phien_ban_adapter=? ORDER BY a.id DESC) a
            ORDER BY r.root_id,r.request_id DESC,b.thu_tu_ky
            """;
        jdbc.query(sql,(org.springframework.jdbc.core.RowCallbackHandler)r->{
            var items=result.computeIfAbsent(r.getLong(1),key->new ArrayList<>());
            var step=new Step();step.request=r.getLong(2);step.order=r.getInt(3);
            if(step.order!=items.size()+1||(!items.isEmpty()&&items.getFirst().request!=step.request))
                throw new HocBongFailure(503,"SIGNING_PLAN_INVALID");
            step.phase=r.getString(4);step.actor=r.getObject(5,Long.class);step.error=r.getString(6);
            items.add(step);
        },plan.adapter,ids.toString(),plan.adapter);
        return result;
    }
    public long count(KyBienBanAccess.Actor actor) {
        tx();return jdbc.queryForObject("SELECT COUNT_BIG(*) "+visibleSql(),Long.class,actor.cv()!=null,actor.user(),actor.pp()!=null,actor.user(),actor.pht()!=null,actor.user());
    }
    protected record Selection(String sql,List<Object> args) { public Selection { args=List.copyOf(args); } }
    protected Selection visibleItems(KyBienBanAccess.Actor a) {
        return new Selection("SELECT r.id "+visibleSql(),new ArrayList<>(List.of(a.cv()!=null,a.user(),a.pp()!=null,a.user(),a.pht()!=null,a.user())));
    }
    public List<Long> semestersForYear(Collection<Long> ids,String year) {
        tx();if(ids.size()>1000)throw HocBongFailure.invalid("academicYear");
        if(semesters==null)throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");
        var terms=semesters.docNhieu(ids.stream().filter(Objects::nonNull).distinct().toList());
        return terms.entrySet().stream().filter(e->Objects.equals(e.getValue().academicYear(),year)).map(Map.Entry::getKey).toList();
    }
    protected Selection filterYear(Selection roots,String year) {
        if(year==null)return roots;
        var ids=jdbc.queryForList("SELECT DISTINCT d.hoc_ky_foundation_id FROM ("+roots.sql()+") x JOIN dbo.hb_kiem_tra_ket_qua r ON r.id=x.id JOIN dbo.kkht_dot_xet d ON d.id=r.dot_xet_id WHERE d.hoc_ky_foundation_id IS NOT NULL",Long.class,roots.args().toArray());
        var matching=semestersForYear(ids,year);var args=new ArrayList<>(roots.args());
        if(matching.isEmpty())return new Selection("SELECT x.id FROM ("+roots.sql()+") x WHERE 1=0",args);
        args.addAll(matching);
        return new Selection("SELECT x.id FROM ("+roots.sql()+") x JOIN dbo.hb_kiem_tra_ket_qua r ON r.id=x.id JOIN dbo.kkht_dot_xet d ON d.id=r.dot_xet_id WHERE d.hoc_ky_foundation_id IN("+String.join(",",Collections.nCopies(matching.size(),"?"))+")",args);
    }
    protected Selection filteredItems(KyBienBanAccess.Actor actor,SigningListQuery query) {
        tx();var roots=filterYear(visibleItems(actor),query.academicYear());if(query.state()==null)return roots;
        var args=new ArrayList<>(roots.args());args.add(plan.adapter);args.add(plan.adapter);args.add(query.state());
        String requests=requestSql().replace("SELECT q.*,r.id review","SELECT q.id request_id,r.id root_id");
        String sql="""
            SELECT x.id FROM (
            """+roots.sql()+"""
            ) x
            OUTER APPLY(SELECT TOP(1) r.request_id FROM (
            """+requests+"""
            ) r WHERE r.root_id=x.id ORDER BY r.request_id DESC) q
            OUTER APPLY(SELECT TOP(1) b.id,b.trang_thai FROM dbo.buoc_ky b WHERE b.yeu_cau_ky_id=q.request_id AND b.trang_thai<>'completed' ORDER BY b.thu_tu_ky) b
            OUTER APPLY(SELECT TOP(1) a.ma_loi FROM dbo.lan_goi_dich_vu_ky a WHERE a.buoc_ky_id=b.id AND a.yeu_cau_ky_id=q.request_id AND a.phien_ban_adapter=? ORDER BY a.id DESC) a
            WHERE CASE WHEN q.request_id IS NULL THEN 'unprepared' WHEN b.id IS NULL THEN 'completed' WHEN a.ma_loi IS NOT NULL THEN 'stopped' ELSE b.trang_thai END=?
            """;
        return new Selection(sql,args);
    }
    public record FilteredSources(List<Source> items,long total) {}
    public FilteredSources readFiltered(KyBienBanAccess.Actor actor,SigningListQuery query) {
        var selected=filteredItems(actor,query);
        long count=jdbc.queryForObject("SELECT COUNT_BIG(*) FROM ("+selected.sql()+") filtered",Long.class,selected.args().toArray());
        var args=new ArrayList<>(selected.args());args.add(Math.multiplyExact(query.page(),query.size()));args.add(query.size());
        var items=jdbc.queryForList("SELECT id FROM ("+selected.sql()+") filtered ORDER BY id DESC OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",Long.class,args.toArray());
        return new FilteredSources(pageSources(items),count);
    }
    public void lock(long review) {
        tx();em.flush();
        if(plan==KyHoSoPlan.AWARDS){long run=source(review).run();new pbl6.ctsv.hocbong.tailieu.repository.TaiLieuRepository(em,jdbc).khoa(run);}
        jdbc.queryForList("SELECT id FROM dbo.hb_kiem_tra_ket_qua WITH(UPDLOCK,HOLDLOCK) WHERE id=?",Long.class,review);
        Integer result=jdbc.queryForObject("DECLARE @r int;EXEC @r=sys.sp_getapplock @Resource=?,@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=5000;SELECT @r",Integer.class,"hocbong:minutes-signing:review:"+review);
        if(result==null||result<0)throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");em.clear();
    }
    /** One actor/key namespace spans prepare and sign, including different review roots. Lock before the root. */
    public void commandFence(long actor,UUID key) {
        tx();
        Integer result=jdbc.queryForObject("DECLARE @r int;EXEC @r=sys.sp_getapplock @Resource=?,@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=5000;SELECT @r",Integer.class,"hocbong:minutes-command:"+actor+":"+key);
        if(result==null||result<0)throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");
    }
    private static final String REQUEST="""
        SELECT q.*,r.id review FROM dbo.yeu_cau_ky q
        JOIN dbo.phien_ban_van_ban v ON v.id=q.phien_ban_van_ban_id
        JOIN dbo.van_ban d ON d.id=v.van_ban_id AND d.ma_phan_he=N'HOC_BONG'
        JOIN dbo.hb_kiem_tra_ket_qua r ON r.phien_van_ban_id=v.id AND r.trang_thai='confirmed'
        WHERE q.phien_ban_adapter=?
        """;

    protected String requestSql() {
        return plan==KyHoSoPlan.MINUTES?REQUEST:REQUEST.replace("JOIN dbo.hb_kiem_tra_ket_qua r ON r.phien_van_ban_id=v.id", "JOIN dbo.hb_tai_lieu_nghiep_vu h ON h.van_ban_id=v.van_ban_id AND h.loai_tai_lieu=N'DANH_SACH_KET_QUA' AND h.loai_pham_vi=N'round' JOIN dbo.hb_kiem_tra_ket_qua r ON r.phien_id=h.phien_ket_qua_id");
    }
    private String visibleSql() {
        return plan==KyHoSoPlan.MINUTES?VISIBLE:VISIBLE.replace("b.thu_tu_ky=2","b.thu_tu_ky=1").replace("p.thu_tu_ky=3","p.thu_tu_ky=2").replace(ADAPTER,plan.adapter).replace("q.phien_ban_van_ban_id=r.phien_van_ban_id", "EXISTS(SELECT 1 FROM dbo.phien_ban_van_ban v JOIN dbo.hb_tai_lieu_nghiep_vu h ON h.van_ban_id=v.van_ban_id WHERE v.id=q.phien_ban_van_ban_id AND h.phien_ket_qua_id=r.phien_id AND h.loai_tai_lieu=N'DANH_SACH_KET_QUA')");
    }
    public long version(long review) {
        tx();if(plan==KyHoSoPlan.MINUTES)return jdbc.queryForObject("SELECT phien_van_ban_id FROM dbo.hb_kiem_tra_ket_qua WHERE id=?",Long.class,review);
        return jdbc.queryForObject("SELECT TOP(1) v.id FROM dbo.hb_kiem_tra_ket_qua r JOIN dbo.hb_tai_lieu_nghiep_vu h ON h.phien_ket_qua_id=r.phien_id AND h.loai_tai_lieu=N'DANH_SACH_KET_QUA' AND h.loai_pham_vi=N'round' JOIN dbo.phien_ban_van_ban v ON v.van_ban_id=h.van_ban_id WHERE r.id=? ORDER BY v.so_phien_ban DESC",Long.class,review);
    }
    public byte[] contextVersion(Source source) {
        if(plan==KyHoSoPlan.MINUTES||source.file()==0)return source.review().getPhienBan();
        return jdbc.queryForObject("SELECT h.phien_ban_ky_thuat FROM dbo.hb_tai_lieu_nghiep_vu h WHERE h.phien_ket_qua_id=? AND h.loai_tai_lieu=N'DANH_SACH_KET_QUA' AND h.loai_pham_vi=N'round'",byte[].class,source.review().getPhienId());
    }
    protected void prepareDocument(long review,long actor) {
        if(plan==KyHoSoPlan.MINUTES)return;
        if(!minutesCompleted(review))throw new HocBongFailure(409,"MINUTES_NOT_SIGNED");
        long version=version(review);
        jdbc.update("UPDATE dbo.phien_ban_van_ban SET trang_thai_noi_dung=N'locked',nguoi_chot_id=?,thoi_diem_chot=SYSDATETIMEOFFSET() WHERE id=? AND thoi_diem_chot IS NULL",actor,version);
        jdbc.update("UPDATE h SET trang_thai=N'locked',cap_nhat_luc=SYSDATETIMEOFFSET() FROM dbo.hb_tai_lieu_nghiep_vu h JOIN dbo.phien_ban_van_ban v ON v.van_ban_id=h.van_ban_id WHERE v.id=? AND h.trang_thai<>N'locked'",version);
    }
    public boolean minutesCompleted(long review) {
        tx();return jdbc.queryForObject("SELECT COUNT(*) FROM dbo.hb_kiem_tra_ket_qua r JOIN dbo.yeu_cau_ky q ON q.phien_ban_van_ban_id=r.phien_van_ban_id AND q.phien_ban_adapter=? WHERE r.id=? AND r.trang_thai='confirmed' AND q.trang_thai='completed' AND (SELECT COUNT(*) FROM dbo.buoc_ky b WHERE b.yeu_cau_ky_id=q.id AND b.trang_thai='completed')=3",Integer.class,ADAPTER,review)==1;
    }
    private Request mapRequest(java.sql.ResultSet r,int ignored)throws java.sql.SQLException {
        var q=new Request();q.id=r.getLong("id");q.review=r.getLong("review");q.category=uuid(r,"danh_muc_ca_id");q.mode=r.getString("che_do_thuc_hien");
        q.actor=r.getLong("nguoi_yeu_cau_id");q.key=uuid(r,"ma_lenh_noi_bo");q.created=r.getObject("thoi_diem_tao",OffsetDateTime.class);q.updated=r.getObject("thoi_diem_cap_nhat",OffsetDateTime.class);q.version=r.getBytes("phien_ban_ky_thuat");return q;
    }
    private static UUID uuid(java.sql.ResultSet r,String column)throws java.sql.SQLException {String value=r.getString(column);return value==null?null:UUID.fromString(value);}
    public Optional<Request> request(long review) {tx();return jdbc.query(requestSql()+" AND r.id=?",this::mapRequest,plan.adapter,review).stream().findFirst();}
    public Optional<Request> prepared(long actor,UUID key) {tx();return jdbc.query(requestSql()+" AND q.nguoi_yeu_cau_id=? AND q.ma_lenh_noi_bo=?",this::mapRequest,plan.adapter,actor,key).stream().findFirst();}
    public long reviewOf(long request) {tx();return jdbc.query(requestSql()+" AND q.id=?",this::mapRequest,plan.adapter,request).stream().findFirst().orElseThrow(()->new HocBongFailure(404,"NOT_FOUND")).review;}
    private static final String STEPS="""
        SELECT b.*,a.id attempt,a.ma_lenh_noi_bo,a.nguoi_thao_tac_noi_bo_id,a.vai_tro_noi_bo_id,
          a.nha_phat_hanh_auth,a.chu_the_auth,a.phien_ban_auth,a.sha256_yeu_cau,a.ma_lien_ket_yeu_cau,
          a.vung_ky_goc_json,a.tep_dau_vao_id,a.sha256_dau_vao_du_kien,a.van_ban_ca_luc_goi_id,
          a.tep_dau_ra_id,a.ma_loi,a.lease_token,a.lease_den,n.chu_ky_ben_ngoai_id,n.du_lieu_bien_nhan_json,
          n.sha256_pdf_da_ky,n.thoi_diem_ky
        FROM dbo.buoc_ky b JOIN dbo.yeu_cau_ky q ON q.id=b.yeu_cau_ky_id
        JOIN dbo.phien_ban_van_ban p ON p.id=q.phien_ban_van_ban_id
        JOIN dbo.van_ban d ON d.id=p.van_ban_id AND d.ma_phan_he=N'HOC_BONG'
        LEFT JOIN dbo.lan_goi_dich_vu_ky a ON a.buoc_ky_id=b.id AND a.yeu_cau_ky_id=q.id AND a.phien_ban_adapter=q.phien_ban_adapter
        LEFT JOIN dbo.bien_nhan_ky n ON n.lan_goi_id=a.id AND n.yeu_cau_ky_id=q.id AND n.buoc_ky_id=b.id AND n.duoc_chon=1
        WHERE q.phien_ban_adapter=?
        """;
    private Step mapStep(java.sql.ResultSet r,int ignored)throws java.sql.SQLException {
        var b=new Step();b.id=r.getLong("id");b.request=r.getLong("yeu_cau_ky_id");b.order=r.getInt("thu_tu_ky");b.role=r.getString("vai_tro_nguoi_ky");b.email=r.getString("email_nguoi_ky");b.phase=r.getString("trang_thai");
        b.attempt=r.getObject("attempt",Long.class);b.actor=r.getObject("nguoi_dung_noi_bo_id",Long.class);b.roleId=r.getObject("vai_tro_noi_bo_id",Long.class);b.issuer=r.getString("nha_phat_hanh_auth");b.account=uuid(r,"chu_the_auth");b.tokenVersion=r.getObject("phien_ban_auth",Long.class);
        b.key=uuid(r,"ma_lenh_noi_bo");var intent=r.getString("sha256_yeu_cau");b.intent=intent==null?null:HexFormat.of().parseHex(intent);b.operation=uuid(r,"ma_lien_ket_yeu_cau");b.geometry=r.getString("vung_ky_goc_json");b.input=r.getObject("tep_dau_vao_id",Long.class);b.inputHash=r.getString("sha256_dau_vao_du_kien");
        b.certificate=uuid(r,"chung_thu_id");b.caUser=uuid(r,"nguoi_dung_ca_id");b.serial=r.getString("so_seri_chung_thu");b.name=r.getString("ten_nguoi_ky");b.document=uuid(r,"van_ban_ca_luc_goi_id");b.receiptId=uuid(r,"chu_ky_ben_ngoai_id");b.receipt=r.getString("du_lieu_bien_nhan_json");b.output=r.getObject("tep_dau_ra_id",Long.class);b.outputHash=b.output==null?null:r.getString("sha256_pdf_da_ky");b.signedAt=b.output==null?null:r.getObject("thoi_diem_ky",OffsetDateTime.class);
        b.error=r.getString("ma_loi");b.lease=uuid(r,"lease_token");b.leaseUntil=r.getObject("lease_den",OffsetDateTime.class);b.created=r.getObject("thoi_diem_tao",OffsetDateTime.class);b.updated=r.getObject("thoi_diem_cap_nhat",OffsetDateTime.class);return b;
    }
    public List<Step> steps(long request) {tx();return jdbc.query(STEPS+" AND q.id=? ORDER BY b.thu_tu_ky",this::mapStep,plan.adapter,request);}
    public Optional<Step> command(long actor,UUID key) {tx();return jdbc.query(STEPS+" AND a.nguoi_thao_tac_noi_bo_id=? AND a.ma_lenh_noi_bo=?",this::mapStep,plan.adapter,actor,key).stream().findFirst();}
    public void save(Object entity) {
        tx();em.flush();
        if(entity instanceof Request q) {
            prepareDocument(q.review,q.actor);
            var source=source(q.review);
            if(source.context().sender()!=q.actor)throw new HocBongFailure(403,"FORBIDDEN");
            q.id=jdbc.queryForObject("""
                DECLARE @ids TABLE(id bigint);
                INSERT dbo.yeu_cau_ky(ma_yeu_cau,phien_ban_van_ban_id,he_thong_cung_cap_id,che_do_thuc_hien,danh_muc_ca_id,trang_thai,nguoi_yeu_cau_id,ma_lenh_noi_bo,thoi_diem_yeu_cau,thoi_diem_tao,thoi_diem_cap_nhat,phien_ban_adapter)
                OUTPUT inserted.id INTO @ids
                SELECT NEWID(),?,h.id,?,?,N'prepared',?,?,?,?,?,?
                FROM dbo.he_thong_ngoai h WHERE h.ma=N'CA_DUT';SELECT id FROM @ids;
                """,Long.class,version(q.review),q.mode,q.category,q.actor,q.key,q.created,q.created,q.updated,plan.adapter);
        } else {
            var b=(Step)entity;
            b.id=jdbc.queryForObject("""
                DECLARE @ids TABLE(id bigint);
                INSERT dbo.buoc_ky(yeu_cau_ky_id,thu_tu_ky,vai_tro_nguoi_ky,email_nguoi_ky,trang_thai,thoi_diem_tao,thoi_diem_cap_nhat)
                OUTPUT inserted.id INTO @ids VALUES(?,?,?,?,?,?,?);SELECT id FROM @ids;
                """,Long.class,b.request,b.order,b.role,b.email,b.phase,b.created,b.updated);
        }
    }
    public void saveStep(Step b) {
        tx();em.flush();
        var q=jdbc.query(requestSql()+" AND q.id=?",this::mapRequest,plan.adapter,b.request).stream().findFirst().orElseThrow(()->new HocBongFailure(404,"NOT_FOUND"));
        long version=version(q.review);
        new pbl6.ctsv.shared.documents.ManagedSigning(jdbc).requireSlot("HOC_BONG",plan.adapter,version,b.request,b.id);
        if(b.key!=null&&b.attempt==null) {
            b.attempt=jdbc.queryForObject("""
                DECLARE @ids TABLE(id bigint);
                INSERT dbo.lan_goi_dich_vu_ky(yeu_cau_ky_id,buoc_ky_id,loai_thao_tac,so_thu_tu_lan_goi,ma_lien_ket_yeu_cau,sha256_yeu_cau,sha256_dau_vao_du_kien,
                  thoi_diem_bat_dau,phien_ban_adapter,tep_dau_vao_id,giai_doan_xu_ly,nha_phat_hanh_auth,chu_the_auth,phien_ban_auth,ma_lenh_noi_bo,nguoi_thao_tac_noi_bo_id,vai_tro_noi_bo_id,vung_ky_goc_json)
                OUTPUT inserted.id INTO @ids VALUES(?,?,N'sign',1,?,?,?,?,?,?,?,?,?,?,?,?,?,?);SELECT id FROM @ids;
                """,Long.class,b.request,b.id,b.operation,HexFormat.of().formatHex(b.intent),b.inputHash,b.updated,plan.adapter,b.input,b.phase,b.issuer,b.account,b.tokenVersion,b.key,b.actor,b.roleId,b.geometry);
        }
        jdbc.update("""
            UPDATE dbo.buoc_ky SET nguoi_dung_noi_bo_id=?,email_nguoi_ky=?,trang_thai=CASE WHEN ?='completed' THEN trang_thai ELSE ? END,nguoi_dung_ca_id=?,chung_thu_id=?,so_seri_chung_thu=?,ten_nguoi_ky=?,
              so_trang=JSON_VALUE(?,'$.page'),toa_do_x=CONVERT(float,JSON_VALUE(?,'$.x')),toa_do_y=CONVERT(float,JSON_VALUE(?,'$.y')),chieu_rong=CONVERT(float,JSON_VALUE(?,'$.width')),chieu_cao=CONVERT(float,JSON_VALUE(?,'$.height')),thoi_diem_cap_nhat=? WHERE id=?
            """,b.actor,b.email,b.phase,b.phase,b.caUser,b.certificate,b.serial,b.name,b.geometry,b.geometry,b.geometry,b.geometry,b.geometry,b.updated,b.id);
        if(b.attempt==null)return;
        if(b.checkedCertificate!=null) {
            var c=b.checkedCertificate;
            jdbc.update("""
                IF NOT EXISTS(SELECT 1 FROM dbo.lan_kiem_tra_chung_thu WHERE buoc_ky_id=? AND chung_thu_ca_id=?)
                BEGIN
                  DECLARE @ids TABLE(id bigint);
                  INSERT dbo.lan_kiem_tra_chung_thu(buoc_ky_id,chung_thu_ca_id,so_seri,nguoi_dung_ca_id,ten_nguoi_so_huu,hieu_luc_tu,hieu_luc_den,trang_thai_ca,hop_le_theo_ca,khoa_rieng_san_sang_theo_ca,thoi_diem_kiem_tra,ket_qua)
                  OUTPUT inserted.id INTO @ids VALUES(?,?,?,?,?,?,?,?,?,?,?,N'verified');
                  UPDATE dbo.buoc_ky SET lan_kiem_tra_chung_thu_id=(SELECT id FROM @ids),thoi_diem_kiem_tra_chung_thu=? WHERE id=?;
                  UPDATE dbo.lan_goi_dich_vu_ky SET lan_kiem_tra_chung_thu_id=(SELECT id FROM @ids) WHERE id=?;
                END
                """,b.id,c.id(),b.id,c.id(),c.serialNumber(),c.user(),c.userDisplay(),c.validFrom().atOffset(java.time.ZoneOffset.UTC),c.validTo().atOffset(java.time.ZoneOffset.UTC),c.status(),c.valid(),c.hasPrivateKey(),b.updated,b.updated,b.id,b.attempt);
        }
        pbl6.ctsv.shared.ca.CaProviderDtos.Receipt receipt=null;
        if(b.receipt!=null) {
            try {receipt=new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules().readValue(b.receipt,pbl6.ctsv.shared.ca.CaProviderDtos.Receipt.class);}
            catch(java.io.IOException invalid){throw new IllegalStateException("Invalid persisted signing receipt",invalid);}
            jdbc.update("""
                IF NOT EXISTS(SELECT 1 FROM dbo.bien_nhan_ky WHERE lan_goi_id=?)
                INSERT dbo.bien_nhan_ky(yeu_cau_ky_id,buoc_ky_id,lan_goi_id,he_thong_cung_cap_id,chu_ky_ben_ngoai_id,van_ban_ben_ngoai_id,
                  nguoi_thao_tac_phia_ca_id,chung_thu_id,so_seri_chung_thu,ten_nguoi_ky,email_nguoi_ky,sha256_van_ban,sha256_pdf_da_ky,trang_thai_chu_ky_phia_ca,duoc_chon,thoi_diem_ky,thoi_diem_tiep_nhan,du_lieu_bien_nhan_json)
                SELECT ?,?,?,q.he_thong_cung_cap_id,?,?,?, ?,?,?,?, ?,?,'valid',1,?,?,? FROM dbo.yeu_cau_ky q WHERE q.id=?;
                """,b.attempt,b.request,b.id,b.attempt,b.receiptId,b.document,b.caUser,b.certificate,b.serial,b.name,b.email,b.inputHash,receipt.signedPdfHash(),receipt.signedAt().atOffset(java.time.ZoneOffset.UTC),b.updated,b.receipt,b.request);
        }
        jdbc.update("""
            UPDATE dbo.lan_goi_dich_vu_ky SET giai_doan_xu_ly=CASE WHEN ?='completed' THEN giai_doan_xu_ly ELSE ? END,ket_luan=?,ma_loi=?,lease_token=?,lease_den=?,van_ban_ca_luc_goi_id=?,
              chu_ky_ca_phan_hoi_id=?,sha256_pdf_phan_hoi=JSON_VALUE(?,'$.signedPdfHash'),tep_dau_ra_id=?,
              co_the_da_thay_doi_ben_ngoai=?,thoi_diem_ket_thuc=CASE WHEN ?='completed' THEN ? ELSE NULL END WHERE id=?
            """,b.phase,b.phase,b.phase,b.error,b.lease,b.leaseUntil,b.document,b.receiptId,b.receipt,b.output,Set.of("upload_intent","sign_intent","unknown").contains(b.phase),b.phase,b.updated,b.attempt);
        if(b.output!=null) {
            jdbc.update("""
                IF NOT EXISTS(SELECT 1 FROM dbo.tep_ket_qua_ky o JOIN dbo.bien_nhan_ky n ON n.id=o.bien_nhan_ky_id WHERE n.lan_goi_id=?)
                INSERT dbo.tep_ket_qua_ky(yeu_cau_ky_id,bien_nhan_ky_id,tep_dinh_kem_id,loai_tep_ket_qua,trang_thai_toan_ven,trang_thai_kiem_tra_chu_ky,phuong_phap_kiem_tra,thoi_diem_tai_ve,thoi_diem_xac_minh)
                SELECT ?,n.id,?,N'step_pdf',N'verified',N'cryptographic_verified',N'pdfbox-bc-sha256',?,? FROM dbo.bien_nhan_ky n WHERE n.lan_goi_id=?;
                """,b.attempt,b.request,b.output,b.updated,b.updated,b.attempt);
            jdbc.update("UPDATE dbo.lan_goi_dich_vu_ky SET giai_doan_xu_ly='completed' WHERE id=?",b.attempt);
            jdbc.update("UPDATE dbo.buoc_ky SET trang_thai='completed' WHERE id=?",b.id);
        }
    }
    public void touch(Request q) {
        tx();em.flush();q.updated=now();
        jdbc.update("""
            UPDATE dbo.yeu_cau_ky SET thoi_diem_cap_nhat=?,trang_thai=CASE WHEN NOT EXISTS(SELECT 1 FROM dbo.buoc_ky b WHERE b.yeu_cau_ky_id=q.id AND b.trang_thai<>'completed') THEN 'completed' ELSE 'signing' END
            FROM dbo.yeu_cau_ky q WHERE q.id=? AND q.phien_ban_adapter=?
            """,q.updated,q.id,plan.adapter);
        q.version=jdbc.queryForObject("SELECT phien_ban_ky_thuat FROM dbo.yeu_cau_ky WHERE id=?",byte[].class,q.id);
    }
    public OffsetDateTime now() { tx();return jdbc.queryForObject("SELECT TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00')",(r,n)->r.getObject(1,OffsetDateTime.class)); }
    public List<Long> due() {
        return jdbc.queryForList("SELECT DISTINCT TOP(10) review FROM ("+requestSql().replace("SELECT q.*,r.id review","SELECT r.id review")+" AND EXISTS(SELECT 1 FROM dbo.lan_goi_dich_vu_ky a WHERE a.yeu_cau_ky_id=q.id AND a.phien_ban_adapter=q.phien_ban_adapter AND a.giai_doan_xu_ly NOT IN('waiting','completed','unknown') AND a.ma_loi IS NULL AND (a.lease_den IS NULL OR a.lease_den<SYSDATETIMEOFFSET()))) candidate ORDER BY review",Long.class,plan.adapter);
    }
    public boolean bound(long file) {
        tx();return jdbc.queryForObject("SELECT COUNT(*) FROM dbo.lan_goi_dich_vu_ky WHERE phien_ban_adapter=? AND (tep_dau_vao_id=? OR tep_dau_ra_id=?)",Integer.class,plan.adapter,file,file)>0;
    }
}
