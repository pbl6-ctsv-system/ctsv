package pbl6.ctsv.hocbong.kkht.cauhinh.quy.mapper;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import pbl6.ctsv.hocbong.kkht.cauhinh.quy.dto.QuyDtos.*;
import pbl6.ctsv.hocbong.kkht.cauhinh.quy.entity.*;

public final class QuyMapper {
    private record QuyBam(String rootId,String semesterId,String cohortId,String groupId,String sourceOpeningBalance,Phien current){}
    private record NhomBam(pbl6.ctsv.hocbong.kkht.phamvi.dto.PhamViNhomDtos.Nhom group,QuyBam fund,String fundEtag){}
    /** Keep the accepted groups-1 fingerprint byte-compatible; readiness is a live UI field. */
    public static java.util.List<?> duLieuBam(DanhSach saved){return saved.groups().stream().map(g->{var f=g.fund();return new NhomBam(g.group(),new QuyBam(f.rootId(),f.semesterId(),f.cohortId(),f.groupId(),f.sourceOpeningBalance(),f.current()),g.fundEtag());}).toList();}
    private final ObjectMapper json;
    public QuyMapper(ObjectMapper json){this.json=json;}
    public Phien phien(PhienQuy v){
        try{return new Phien(id(v.getId()),v.getPhienBan(),id(v.getPhienTruocId()),v.getSoSinhVien(),tien(v.getTongHocPhi()),tien(v.getSoDuKyTruoc()),
            tien(v.getQuyPhatSinh()),tien(v.getQuySuDung()),v.getPhienNguon(),json.readTree(v.getCanCuJson()),id(v.getNguoiTaoId()),v.getTaoLuc());}
        catch(java.io.IOException e){throw new IllegalStateException("Invalid fund basis",e);}
    }
    public Quy quy(long semester,long cohort,long major,NhomQuy root,PhienQuy current){return new Quy(root==null?null:id(root.getId()),""+semester,""+cohort,""+major,
        root==null?null:tien(root.getSoDuKyTruoc()),current==null?null:phien(current),!balanceMatches(root,current));}
    private boolean balanceMatches(NhomQuy root,PhienQuy current){
        if(root==null||root.getSoDuKyTruoc()==null||current==null||current.getSoDuKyTruoc()==null||root.getSoDuKyTruoc().compareTo(current.getSoDuKyTruoc())!=0)return false;
        try{var basis=json.readTree(current.getCanCuJson());return id(root.getId()).equals(basis.path("openingBalanceRootId").asText())
            &&java.util.Objects.equals(root.getCanCuSoDu(),basis.path("openingBalanceBasis").isNull()?null:basis.path("openingBalanceBasis").asText());}
        catch(java.io.IOException e){throw new IllegalStateException("Invalid fund basis",e);}
    }
    public static String tien(BigDecimal value){return value==null?null:value.stripTrailingZeros().toPlainString();}
    /** Same namespace/bytes as the original fund service; usable by completion proof without a service cycle. */
    public static String etag(ObjectMapper json,long term,String cohort,String major,NhomQuy root){
        try{return "\""+java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(java.security.MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(java.util.Arrays.asList("hocbong:fund:1",term,cohort,major,root==null?null:root.getId(),root==null?null:root.getPhienBan()))))+"\"";}
        catch(Exception e){throw new IllegalStateException("Cannot fingerprint fund",e);}
    }
    private static String id(Long value){return value==null?null:value.toString();}
}
