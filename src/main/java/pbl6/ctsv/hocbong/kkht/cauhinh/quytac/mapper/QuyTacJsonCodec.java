package pbl6.ctsv.hocbong.kkht.cauhinh.quytac.mapper;

import pbl6.ctsv.hocbong.kkht.cauhinh.quytac.dto.QuyTacDtos;
import pbl6.ctsv.hocbong.kkht.cauhinh.quytac.entity.PhienQuyTac;
import pbl6.ctsv.hocbong.kkht.cauhinh.quytac.validation.QuyTacValidator;
import com.fasterxml.jackson.databind.ObjectMapper;
/** Typed persistence JSON formats; no repository, transaction or HTTP ownership. */
public final class QuyTacJsonCodec {
    private final ObjectMapper json;
    public QuyTacJsonCodec(ObjectMapper json){this.json=json;}
    public void apply2(PhienQuyTac row,QuyTacDtos.CommandV2 c){
        row.setDecisionNumber(c.decisionNumber());row.setParentVersionId(c.parentVersionId());row.setLegalBasis(c.legalBasis());row.setEffectiveFrom(c.effectiveFrom());row.setEffectiveTo(c.effectiveTo());
        row.setConditionsJson(encode(c.conditions()));row.setLevelsJson(encode(c.levels()));
        var calculation=QuyTacDtos.calculation();row.setPriorityJson(encode(new QuyTacDtos.Priority(calculation.levelOrder(),calculation.rankingOrder(),calculation.fallback())));
        row.setTuitionJson(encode(new QuyTacDtos.TuitionBasis(calculation.tuitionBasis(),calculation.rounding())));
        row.setTieJson(null);row.setLastSlotRatio(null);row.setLastSlotMode(null);
    }
    public QuyTacDtos.CommandV2 command2(PhienQuyTac row){
        try{
            var n=json.createObjectNode().put("decisionNumber",row.getDecisionNumber()).put("legalBasis",row.getLegalBasis()).put("effectiveFrom",row.getEffectiveFrom().toString());
            if(row.getEffectiveTo()==null)n.putNull("effectiveTo");else n.put("effectiveTo",row.getEffectiveTo().toString());
            if(row.getParentVersionId()==null)n.putNull("parentVersionId");else n.put("parentVersionId",row.getParentVersionId().toString());
            n.set("conditions",json.readTree(row.getConditionsJson()));n.set("levels",json.readTree(row.getLevelsJson()));
            var expected=QuyTacDtos.calculation();
            if(!json.readTree(row.getPriorityJson()).equals(json.valueToTree(new QuyTacDtos.Priority(expected.levelOrder(),expected.rankingOrder(),expected.fallback())))
                ||!json.readTree(row.getTuitionJson()).equals(json.valueToTree(new QuyTacDtos.TuitionBasis(expected.tuitionBasis(),expected.rounding())))
                ||row.getTieJson()!=null||row.getLastSlotRatio()!=null||row.getLastSlotMode()!=null)throw new IllegalStateException("Invalid format2 calculation");
            return QuyTacValidator.command(n);
        }catch(Exception e){throw new IllegalStateException("Stored rule format2 is invalid",e);}
    }
    private String encode(Object body) { try { return json.writeValueAsString(body); } catch(Exception e) { throw new IllegalStateException("Cannot encode rule JSON",e); } }
}
