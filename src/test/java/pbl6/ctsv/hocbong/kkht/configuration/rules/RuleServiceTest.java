package pbl6.ctsv.hocbong.kkht.configuration.rules;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import pbl6.ctsv.hocbong.kkht.configuration.rules.entity.RuleVersion;
import pbl6.ctsv.hocbong.kkht.round.RoundAccess;
import pbl6.ctsv.hocbong.kkht.round.RoundFailure;
import pbl6.ctsv.hocbong.kkht.round.entity.ScholarshipAudit;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class RuleServiceTest {
    private final RuleRepository repository=mock(RuleRepository.class);
    private final RoundAccess.Actor actor=new RoundAccess.Actor(10,null,20L);
    private RuleService service;
    private RuleVersion row;
    @BeforeEach void setup() {
        service=new RuleService(repository,RuleFixtures.JSON,Clock.fixed(Instant.parse("2026-11-26T00:00:00Z"),ZoneOffset.UTC));
        row=new RuleVersion();row.setNumber(7);row.setStatus("draft");
        var c=RuleFixtures.command();row.setLegalBasis(c.legalBasis());row.setEffectiveFrom(c.effectiveFrom());row.setEffectiveTo(c.effectiveTo());
        row.setConditionsJson(RuleFixtures.JSON.valueToTree(c.conditions()).toString());
        row.setLevelsJson(RuleFixtures.JSON.valueToTree(c.levels()).toString());row.setPriorityJson(RuleFixtures.JSON.valueToTree(c.priority()).toString());
        row.setTuitionJson(RuleFixtures.JSON.valueToTree(c.tuitionBasis()).toString());row.setTieJson(RuleFixtures.JSON.valueToTree(c.tiePolicy()).toString());
        row.setLastSlotRatio(new java.math.BigDecimal("0.5000000000"));row.setLastSlotMode("REMAINING_FUND");
        ReflectionTestUtils.setField(row,"id",7L);ReflectionTestUtils.setField(row,"version",new byte[]{0,0,0,0,0,0,0,1});
        when(repository.get(7)).thenReturn(row);when(repository.lock(7)).thenReturn(row);when(repository.nextNumber()).thenReturn(8);
        doAnswer(call->{var entity=(RuleVersion)call.getArgument(0);ReflectionTestUtils.setField(entity,"id",entity.getId()==null?8L:entity.getId());ReflectionTestUtils.setField(entity,"version",new byte[]{0,0,0,0,0,0,0,2});return null;}).when(repository).save(any());
    }
    @Test void HB_RULE_05_createUsesServerVersionAndRetainsFullTypedSnapshotWithAudit() throws Exception {
        var view=service.createV2(RuleFixtures.commandV2(),actor);
        assertThat(view.body().id()).isEqualTo("8");assertThat(view.body().version()).isEqualTo(8);
        assertThat(view.body().status()).isEqualTo("draft");assertThat(view.body().usedAt()).isNull();
        assertThat(view.body().levels().A().tuitionMultiplier()).isEqualTo("1.5000");
        var event=org.mockito.ArgumentCaptor.forClass(ScholarshipAudit.class);verify(repository).audit(event.capture());
        assertThat(event.getValue().getAction()).isEqualTo("rule.created");assertThat(event.getValue().getUserId()).isEqualTo(10);
        assertThat(event.getValue().getBeforeData()).isNull();assertThat(event.getValue().getOccurredAt()).isEqualTo(OffsetDateTime.parse("2026-11-26T00:00:00Z"));
        assertThat(RuleFixtures.JSON.readTree(event.getValue().getAfterData()).at("/calculation/tuitionBasis").textValue()).isEqualTo("ACTUAL_PAID_TUITION");
    }
    @Test void HB_RULE_06_updatePreservesBusinessVersionAndReturnsFreshTagAndBeforeAfter() {
        format2();var old=service.get(7);var body=RuleFixtures.bodyV2();body.put("legalBasis","SYN changed metadata");
        var next=service.updateV2(7,RuleV2Rules.command(body),old.etag(),actor);
        assertThat(next.body().version()).isEqualTo(7);assertThat(next.etag()).isNotEqualTo(old.etag());
        verify(repository,never()).nextNumber();verify(repository).audit(argThat(e->e.getAction().equals("rule.updated")&&e.getBeforeData()!=null&&e.getAfterData()!=null));
    }
    @Test void HB_RULE_06_preconditionErrorsNeverPersistOrAudit() {
        for(String tag:new String[]{null,"*","W/\"v\"","\"a\", \"b\"","\"stale\""})assertThatThrownBy(()->service.updateV2(7,RuleFixtures.commandV2(),tag,actor)).isInstanceOf(RoundFailure.class);
        verify(repository,never()).save(any());verify(repository,never()).audit(any());
    }
    @Test void HB_RULE_07_usedVersionRemainsImmutableAndItsUsageChangesRepresentationTag() {
        format2();var old=service.get(7);row.setStatus("used");ReflectionTestUtils.setField(row,"usedAt",OffsetDateTime.parse("2026-11-26T01:00:00Z"));
        var used=service.get(7);assertThat(used.body().usedAt()).isEqualTo("2026-11-26T01:00:00Z");assertThat(used.etag()).isNotEqualTo(old.etag());
        assertThatThrownBy(()->service.updateV2(7,RuleFixtures.commandV2(),used.etag(),actor)).hasMessage("RULE_VERSION_IN_USE");verify(repository,never()).save(any());
        service.validateSelection(7,true,"CN");
    }
    @Test void HB_RULE_04_listKeepsRequestedPageAndTotalWithoutMutations() {
        format2();when(repository.list(2,2,10)).thenReturn(List.of(row));when(repository.count(2)).thenReturn(21L);
        var page=service.list(new int[]{2,10});assertThat(page.page()).isEqualTo(2);assertThat(page.size()).isEqualTo(10);assertThat(page.totalElements()).isEqualTo(21);assertThat(page.items()).extracting(RuleDtos.ReadModel::id).containsExactly("7");verify(repository,never()).save(any());
    }
    @Test void HB_RULE_09_auditFailureIsPropagatedForTransactionRollback() {
        doThrow(new IllegalStateException("synthetic audit failure")).when(repository).audit(any());
        assertThatThrownBy(()->service.createV2(RuleFixtures.commandV2(),actor)).hasMessage("synthetic audit failure");
    }
    @Test void HB_RULE_11_corruptStoredJsonFailsClosedInsteadOfReturningUncheckedRules() {
        row.setConditionsJson("{}");assertThatThrownBy(()->service.get(7)).isInstanceOf(IllegalStateException.class);
    }
    private void format2(){
        var c=RuleFixtures.commandV2();row.setFormatVersion((byte)2);row.setDecisionNumber(c.decisionNumber());row.setLegalBasis(c.legalBasis());row.setEffectiveFrom(c.effectiveFrom());
        row.setConditionsJson(RuleFixtures.JSON.valueToTree(c.conditions()).toString());row.setLevelsJson(RuleFixtures.JSON.valueToTree(c.levels()).toString());
        var calc=RuleDtos.calculation();row.setPriorityJson(RuleFixtures.JSON.valueToTree(new RuleDtos.Priority(calc.levelOrder(),calc.rankingOrder(),calc.fallback())).toString());
        row.setTuitionJson(RuleFixtures.JSON.valueToTree(new RuleDtos.TuitionBasis(calc.tuitionBasis(),calc.rounding())).toString());row.setTieJson(null);row.setLastSlotRatio(null);row.setLastSlotMode(null);
    }
    @Test void legacyReadsKeepMeaningButOldWritesAndRuleSelectionAreClosed(){
        var read=service.get(7);assertThat(((RuleDtos.Detail)read.body()).conditions().withinStandardDuration()).isTrue();
        assertThat(((RuleDtos.Detail)read.body()).lockReason()).isEqualTo("LEGACY_FORMAT");
        assertThatThrownBy(()->service.create(RuleFixtures.command(),actor)).hasMessage("CONTRACT_UPGRADE_REQUIRED");
        assertThatThrownBy(()->service.update(7,RuleFixtures.command(),read.etag(),actor)).hasMessage("CONTRACT_UPGRADE_REQUIRED");
        assertThatThrownBy(()->service.validateSelection(7,false,"KHONG_LOC")).hasMessage("LEGACY_RULE_REVIEW_REQUIRED");verify(repository,never()).save(any());
    }
    @Test void secondRootAndParentWithChildrenFailBeforeSave(){
        when(repository.count(2)).thenReturn(1L);assertThatThrownBy(()->service.createV2(RuleFixtures.commandV2(),actor)).hasMessage("RULE_ROOT_ALREADY_EXISTS");
        format2();when(repository.hasChildren(7)).thenReturn(true);assertThatThrownBy(()->service.updateV2(7,RuleFixtures.commandV2(),service.get(7).etag(),actor)).hasMessage("RULE_HAS_DESCENDANTS");verify(repository,never()).save(any());
    }
    @Test void canonicalNoopKeepsTagAndAudit(){format2();var before=service.get(7);assertThat(service.updateV2(7,RuleFixtures.commandV2(),before.etag(),actor)).isEqualTo(before);verify(repository,never()).save(any());verify(repository,never()).audit(any());}
}
