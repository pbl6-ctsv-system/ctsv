package pbl6.ctsv.hocbong.kkht.cauhinh.quy.mapper;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import pbl6.ctsv.hocbong.kkht.cauhinh.quy.dto.QuyDtos.*;
import pbl6.ctsv.hocbong.kkht.cauhinh.quy.entity.*;

public final class QuyMapper {
    private final ObjectMapper json;
    public QuyMapper(ObjectMapper json){this.json=json;}
    public Phien phien(PhienQuy v){
        try{return new Phien(id(v.getId()),v.getPhienBan(),id(v.getPhienTruocId()),v.getSoSinhVien(),tien(v.getTongHocPhi()),tien(v.getSoDuKyTruoc()),
            tien(v.getQuyPhatSinh()),tien(v.getQuySuDung()),v.getPhienNguon(),json.readTree(v.getCanCuJson()),id(v.getNguoiTaoId()),v.getTaoLuc());}
        catch(java.io.IOException e){throw new IllegalStateException("Invalid fund basis",e);}
    }
    public Quy quy(long semester,long cohort,long major,NhomQuy root,PhienQuy current){return new Quy(root==null?null:id(root.getId()),""+semester,""+cohort,""+major,
        root==null?null:tien(root.getSoDuKyTruoc()),current==null?null:phien(current));}
    public static String tien(BigDecimal value){return value==null?null:value.stripTrailingZeros().toPlainString();}
    private static String id(Long value){return value==null?null:value.toString();}
}
