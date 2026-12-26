package pbl6.ctsv.hocbong.kkht.dotxet;

import java.util.*;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.hocbong.access.HocBongAccess.Actor;
import pbl6.ctsv.hocbong.forms.*;
import static pbl6.ctsv.hocbong.forms.FormDtos.*;
import static org.assertj.core.api.Assertions.*;

/** Existing guarded NCTDT07 TEST; synthetic entities and commands roll back. */
class FormDraftDeleteSqlIT extends SponsoredApplicationSqlIT {
 Detail draft(Actor actor){try{return formService.create(new Create(Kind.TAI_TRO_HO_SO,"syn_delete","SYN delete draft",FormSchema.fields(json.readTree(FIELDS))),UUID.randomUUID(),actor).detail();}catch(Exception e){throw new AssertionError(e);}}
 @Test void draftDeletionIsAtomicWithAuditAndReplaysWithoutTheDeletedRow(){fixture(actor->{
  var d=draft(actor);long id=Long.parseLong(d.id());UUID key=UUID.randomUUID();
  var result=formService.delete(id,key,d.etag(),actor);assertThat(result.replayed()).isFalse();
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.hb_form_phien_ban WHERE id=?",Integer.class,id)).isZero();
  assertThat(formService.lookup(Kind.TAI_TRO_HO_SO,key,actor).operation()).isEqualTo("delete");
  assertThat(formService.delete(id,key,d.etag(),actor).replayed()).isTrue();
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.hb_nhat_ky WHERE correlation_id=? AND hanh_dong='form.delete'",Integer.class,key)).isEqualTo(1);
  assertThatThrownBy(()->formService.get(id,actor)).hasMessage("NOT_FOUND");
 });}
 @Test void removingInheritedDraftPreservesPublishedParentAndAllowsNewDraft(){fixture(actor->{
  var d=draft(actor);long id=Long.parseLong(d.id());var published=formService.release(id,UUID.randomUUID(),d.etag(),actor).detail();
  var inherited=formService.inherit(id,UUID.randomUUID(),published.etag(),actor).detail();formService.delete(Long.parseLong(inherited.id()),UUID.randomUUID(),inherited.etag(),actor);
  assertThat(formService.get(id,actor)).isEqualTo(published);
  var next=formService.inherit(id,UUID.randomUUID(),published.etag(),actor).detail();assertThat(next.id()).isNotEqualTo(inherited.id());assertThat(next.parentId()).isEqualTo(published.id());
 });}
 @Test void publicationAndRowversionStillProtectTheDraftFromStaleDeletion(){fixture(actor->{
  var d=draft(actor);long id=Long.parseLong(d.id());var published=formService.release(id,UUID.randomUUID(),d.etag(),actor).detail();
  assertThatThrownBy(()->formService.delete(id,UUID.randomUUID(),d.etag(),actor)).hasMessage("VERSION_CONFLICT");
  assertThatThrownBy(()->formService.delete(id,UUID.randomUUID(),published.etag(),actor)).hasMessage("FORM_IMMUTABLE");
  assertThat(formService.get(id,actor)).isEqualTo(published);
 });}
 @Test void databaseContinuesToRejectDeletionOfPublishedForms(){assertThatThrownBy(()->fixture(actor->{
  var d=draft(actor);long id=Long.parseLong(d.id());formService.release(id,UUID.randomUUID(),d.etag(),actor);
  jdbc.update("DELETE FROM dbo.hb_form_phien_ban WHERE id=?",id);
 })).hasStackTraceContaining("HB_FORM_IMMUTABLE");}
}
