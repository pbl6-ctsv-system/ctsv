package pbl6.ctsv.hocbong.kkht.cauhinh.quytac.service;

import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.api.QuyTacApDungAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.cauhinh.quytac.dto.QuyTacDtos;
import pbl6.ctsv.hocbong.kkht.cauhinh.quytac.entity.PhienQuyTac;
import pbl6.ctsv.hocbong.kkht.cauhinh.quytac.mapper.QuyTacJsonCodec;
import pbl6.ctsv.hocbong.kkht.cauhinh.quytac.mapper.QuyTacMapper;
import pbl6.ctsv.hocbong.kkht.cauhinh.quytac.repository.QuyTacRepository;
import pbl6.ctsv.hocbong.kkht.cauhinh.quytac.validation.QuyTacValidator;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import pbl6.ctsv.hocbong.validation.HocBongEtagGuard;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.UUID;

public class QuyTacService implements QuyTacApDungAccess {
    private final QuyTacRepository repository;
    private final QuyTacJsonCodec codec;
    private final QuyTacMapper mapper;
    private final Clock clock;
    private final NhatKyHocBongWriter nhatKy;
    private final ObjectMapper json;
    public QuyTacService(QuyTacRepository repository,ObjectMapper json,Clock clock,NhatKyHocBongWriter nhatKy) { this.repository=repository;this.codec=new QuyTacJsonCodec(json);this.mapper=new QuyTacMapper(json,codec);this.clock=clock;this.nhatKy=nhatKy;this.json=json; }
    public QuyTacDtos.View get(long id) { return view(repository.get(id)); }
    @Override public void khoaGhi(){repository.khoaGhi();}
    @Override public BanChup chup(long id){
        var row=repository.get(id);
        if(row.getFormatVersion()!=2)throw new HocBongFailure(409,"LEGACY_RULE_REVIEW_REQUIRED");
        var command=codec.command2(row);
        try{return new BanChup(json.writeValueAsString(command),command.conditions().stream().map(QuyTacDtos.Condition::type).collect(java.util.stream.Collectors.toSet()));}
        catch(com.fasterxml.jackson.core.JsonProcessingException e){throw new IllegalStateException("Cannot snapshot policy",e);}
    }
    @Override public void kiemTraLuaChon(long quyTacId,boolean graduation,String type){
        var row=repository.lock(quyTacId);
        if(row.getFormatVersion()!=2)throw new HocBongFailure(409,"LEGACY_RULE_REVIEW_REQUIRED");
        var types=codec.command2(row).conditions().stream().map(QuyTacDtos.Condition::type).toList();
        if(graduation&&!types.contains("GRADUATION_ELIGIBLE")||!"KHONG_LOC".equals(type)&&!types.contains("PROGRAM_TYPE"))throw new HocBongFailure(409,"RULE_OPTIONS_INVALID");
    }
    public QuyTacDtos.Page list(int format,int[] page){
        var rows=repository.list(format,page[0],page[1]);
        var ids=rows.stream().filter(this::canKiemTraPhienCon).map(PhienQuyTac::getId).toList();
        var parents=ids.isEmpty()?java.util.Set.<Long>of():repository.cacPhienCoCon(ids);
        return new QuyTacDtos.Page(rows.stream().map(row->mapper.detail(row,parents.contains(row.getId()))).toList(),page[0],page[1],repository.count(format));
    }
    public QuyTacDtos.View tao(QuyTacDtos.CommandV2 command,HocBongAccess.Actor actor){
        repository.khoaGhi();
        if(command.parentVersionId()==null){
            if(repository.count(2)>0)throw new HocBongFailure(409,"RULE_ROOT_ALREADY_EXISTS");
            QuyTacValidator.bootstrap(command);
        }else{
            var parent=repository.lock(command.parentVersionId());
            if(parent.getFormatVersion()!=2)throw new HocBongFailure(409,"LEGACY_RULE_REVIEW_REQUIRED");
            QuyTacValidator.subset(command,codec.command2(parent));
        }
        var row=new PhienQuyTac();row.setFormatVersion((byte)2);row.setNumber(repository.soTiepTheo());row.setStatus("draft");codec.apply2(row,command);repository.save(row);
        var result=view(row);ghiNhatKy(actor,"rule.created",null,result.body());return result;
    }
    public QuyTacDtos.View capNhat(long id,QuyTacDtos.CommandV2 command,String tag,HocBongAccess.Actor actor){
        repository.khoaGhi();var row=repository.lock(id);var before=view(row);HocBongEtagGuard.match(before.etag(),tag);
        if(row.getFormatVersion()!=2)throw new HocBongFailure(409,"LEGACY_RULE_REVIEW_REQUIRED");
        if(row.getUsedAt()!=null||!"draft".equals(row.getStatus()))throw new HocBongFailure(409,"RULE_VERSION_IN_USE");
        if(repository.coPhienCon(id))throw new HocBongFailure(409,"RULE_HAS_DESCENDANTS");
        if(!java.util.Objects.equals(row.getParentVersionId(),command.parentVersionId())||!row.getDecisionNumber().equals(command.decisionNumber()))throw new HocBongFailure(409,"RULE_INHERITANCE_INVALID");
        if(command.parentVersionId()==null)QuyTacValidator.bootstrap(command);
        else {
            var parent=repository.lock(command.parentVersionId());QuyTacValidator.subset(command,codec.command2(parent));
            // Native lock clears the persistence context. Reload the child before mutating it.
            row=repository.get(id);
        }
        if(command.equals(codec.command2(row)))return before;
        codec.apply2(row,command);repository.save(row);var after=view(row);ghiNhatKy(actor,"rule.updated",before.body(),after.body());return after;
    }

    private void ghiNhatKy(HocBongAccess.Actor actor,String action,QuyTacDtos.ReadModel before,QuyTacDtos.ReadModel after){
        nhatKy.ghi(new NhatKyHocBongWriter.SuKien(actor.userId(),actor.roleId(),"rule_version",Long.parseLong(after.id()),"HOC_BONG",action,before,after,OffsetDateTime.now(clock),UUID.randomUUID()));
    }
    private boolean canKiemTraPhienCon(PhienQuyTac row){return row.getFormatVersion()==2&&row.getUsedAt()==null&&"draft".equals(row.getStatus());}
    private QuyTacDtos.View view(PhienQuyTac row){return mapper.view(row,canKiemTraPhienCon(row)&&repository.coPhienCon(row.getId()));}
}
