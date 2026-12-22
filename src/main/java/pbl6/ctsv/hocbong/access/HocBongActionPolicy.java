package pbl6.ctsv.hocbong.access;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;

/** UI projection only; the existing command services remain authoritative for CAS, fences and source freshness. */
public final class HocBongActionPolicy {
 public record State(boolean mutable,boolean currentCompletedRun) {public static final State NONE=new State(false,false);}
 public static List<String> actions(Set<String> permissions,String path,JsonNode value,State state){
  var actions=new ArrayList<String>();
  boolean read=permissions.contains(QuyenHocBong.READ),manage=permissions.contains(QuyenHocBong.MANAGE),config=permissions.contains(QuyenHocBong.CONFIG);
  if(read)actions.add("round.read");
  if(path.contains("/kkht/nhom-ctdt")&&config){
   if(!path.contains("/so-du")){
    if(value.has("items")||value.has("catalogRevision"))actions.add("group.create");
    if(value.has("id")&&!value.path("deleted").asBoolean())actions.add("group.balance.manage");
    if(value.path("editable").asBoolean()){actions.add("group.members.update");actions.add("group.delete");}
   }else if(value.path("editable").asBoolean())actions.add("group.balance.update");
  }
  if(path.endsWith("/kkht/dot-xet")&&value.has("items")&&manage)actions.add("round.create");
  if(path.contains("/phien-quy-tac")){
   if(config&&value.has("items"))actions.add("rule.create");
   if(config&&value.path("formatVersion").asInt()==2){actions.add("rule.inherit");if(value.path("editable").asBoolean())actions.add("rule.update");}
  }
  if(manage&&state.mutable()){
   if(value.has("inputModel")&&(value.path("inputModel").asText().equals("GROUPED")||value.path("inputModel").asText().equals("LEGACY")))actions.add("round.update");
   if(path.contains("/quy")){actions.add("fund.preview");if(value.has("previewRevision"))actions.add("fund.confirm");}
   if(path.endsWith("/ngu-canh-chay-xet")&&value.path("canStart").asBoolean())actions.add("run.start");
   if(state.currentCompletedRun()&&(path.contains("/lan-xet/"))){actions.add("selection.confirm");actions.add("export.confirm");}
  }
  if(manage&&path.endsWith("/ngu-canh-chay-xet"))actions.add("run.replay");
  if(manage&&value.path("resultAvailable").asBoolean()&&path.contains("/lan-xet/"))actions.add("export.replay");
  if(read&&path.contains("/ban-xuat"))actions.add("export.download");
  boolean decision=permissions.contains(QuyenHocBong.DECISION);
  if(permissions.contains(QuyenHocBong.SIGN)&&"confirmed".equals(value.path("review").path("state").asText()))actions.add("minutes-signing.open");
  if((decision||permissions.contains(QuyenHocBong.CONFIRM))&&path.contains("/kiem-tra"))actions.add("review.read");
  if(decision&&path.endsWith("/hoi-dong/kiem-tra")&&value.path("canSubmit").asBoolean())actions.add("review.submit");
  if(permissions.contains(QuyenHocBong.CONFIRM)&&path.contains("/kiem-tra")&&"submitted".equals(value.path("review").path("state").asText())){
   actions.add("review.request-changes");actions.add("review.confirm");
  }
  if(decision&&path.contains("/hoi-dong")){
   if(value.path("canSave").asBoolean()){actions.add("council.preview");actions.add("council.save");}
   if(value.has("datasetHash")&&"draft".equals(value.path("state").asText()))actions.add("council.document.create");
  }
  if(decision&&path.contains("/tai-lieu")){
   if(path.endsWith("/tai-lieu")&&value.has("items"))actions.add("document.create");
   if("draft".equals(value.path("state").asText())&&value.has("version"))actions.add("document.replace");
  }
  if((manage||decision)&&permissions.contains(QuyenHocBong.UPLOAD)&&path.endsWith("/tep"))actions.add("file.upload");
  return List.copyOf(actions);
 }
 private HocBongActionPolicy(){}
}
