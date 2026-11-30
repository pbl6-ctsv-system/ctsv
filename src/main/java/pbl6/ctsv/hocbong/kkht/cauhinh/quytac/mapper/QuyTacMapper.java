package pbl6.ctsv.hocbong.kkht.cauhinh.quytac.mapper;

import pbl6.ctsv.hocbong.kkht.cauhinh.quytac.dto.QuyTacDtos;
import pbl6.ctsv.hocbong.kkht.cauhinh.quytac.entity.PhienQuyTac;
import pbl6.ctsv.hocbong.kkht.cauhinh.quytac.validation.QuyTacLichSuValidator;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.security.MessageDigest;import java.nio.charset.StandardCharsets;
import java.util.Base64;
/** Whitelisted wire projection and exact strong representation tag; no repository calls. */
public final class QuyTacMapper {
    private final ObjectMapper json;private final QuyTacJsonCodec codec;
    public QuyTacMapper(ObjectMapper json,QuyTacJsonCodec codec){this.json=json;this.codec=codec;}
    public QuyTacDtos.ReadModel detail(PhienQuyTac row,boolean coPhienCon) {
        if(row.getFormatVersion()==2){
            var c=codec.command2(row);String reason=row.getUsedAt()!=null||!"draft".equals(row.getStatus())?"USED":coPhienCon?"HAS_DESCENDANTS":null;
            return new QuyTacDtos.DetailV2(row.getId().toString(),row.getNumber(),2,c.decisionNumber(),c.legalBasis(),c.effectiveFrom().toString(),c.effectiveTo()==null?null:c.effectiveTo().toString(),c.parentVersionId()==null?null:c.parentVersionId().toString(),c.conditions(),c.levels(),row.getStatus(),row.getUsedAt()==null?null:row.getUsedAt().toInstant().toString(),reason==null,reason,QuyTacDtos.calculation());
        }
        if(row.getFormatVersion()!=1)throw new IllegalStateException("Unknown stored rule format");
        try {
            var node=json.createObjectNode().put("legalBasis",row.getLegalBasis()).put("effectiveFrom",row.getEffectiveFrom().toString());
            if(row.getEffectiveTo()==null)node.putNull("effectiveTo");else node.put("effectiveTo",row.getEffectiveTo().toString());
            node.set("conditions",json.readTree(row.getConditionsJson()));node.set("levels",json.readTree(row.getLevelsJson()));node.set("priority",json.readTree(row.getPriorityJson()));
            node.set("tuitionBasis",json.readTree(row.getTuitionJson()));node.set("tiePolicy",json.readTree(row.getTieJson()));
            node.putObject("lastSlot").put("minimumRemainderRatio",row.getLastSlotRatio().toPlainString()).put("comparison","GT").put("amountMode",row.getLastSlotMode());
            var c=QuyTacLichSuValidator.command(node);
            return new QuyTacDtos.Detail(row.getId().toString(),row.getNumber(),c.legalBasis(),c.effectiveFrom().toString(),c.effectiveTo()==null?null:c.effectiveTo().toString(),
                    c.conditions(),c.levels(),c.priority(),c.tuitionBasis(),c.tiePolicy(),c.lastSlot(),row.getStatus(),
                    row.getUsedAt()==null?null:row.getUsedAt().toInstant().toString());
        } catch(Exception e) { throw new IllegalStateException("Stored rule version is invalid",e); }
    }
    public QuyTacDtos.View view(PhienQuyTac row,boolean coPhienCon) {
        var body=detail(row,coPhienCon);
        try {
            var hash=MessageDigest.getInstance("SHA-256");hash.update(("hocbong:rule:"+row.getId()+"|application/json|").getBytes(StandardCharsets.UTF_8));hash.update(row.getVersion());
            return new QuyTacDtos.View(body,"\""+Base64.getUrlEncoder().withoutPadding().encodeToString(hash.digest(json.writeValueAsBytes(body)))+"\"");
        } catch(Exception e) { throw new IllegalStateException("Cannot encode rule representation",e); }
    }
}
