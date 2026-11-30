package pbl6.ctsv.hocbong.kkht.cauhinh.quytac;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.cauhinh.quytac.dto.QuyTacDtos;
import pbl6.ctsv.hocbong.kkht.cauhinh.quytac.entity.PhienQuyTac;
import pbl6.ctsv.hocbong.kkht.cauhinh.quytac.repository.QuyTacRepository;
import pbl6.ctsv.hocbong.kkht.cauhinh.quytac.service.QuyTacService;
import pbl6.ctsv.hocbong.kkht.cauhinh.quytac.validation.QuyTacValidator;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class QuyTacServiceTest {
    final NhatKyHocBongWriter nhatKy=mock(NhatKyHocBongWriter.class);
    private final QuyTacRepository repository=mock(QuyTacRepository.class);
    private final HocBongAccess.Actor actor=new HocBongAccess.Actor(10,null,20L);
    private QuyTacService service;
    private PhienQuyTac row;
    @BeforeEach void setup() {
        service=new QuyTacService(repository,QuyTacFixtures.JSON,Clock.fixed(Instant.parse("2026-11-26T00:00:00Z"),ZoneOffset.UTC),nhatKy);
        row=new PhienQuyTac();row.setNumber(7);row.setStatus("draft");
        var c=QuyTacFixtures.command();row.setLegalBasis(c.legalBasis());row.setEffectiveFrom(c.effectiveFrom());row.setEffectiveTo(c.effectiveTo());
        row.setConditionsJson(QuyTacFixtures.JSON.valueToTree(c.conditions()).toString());
        row.setLevelsJson(QuyTacFixtures.JSON.valueToTree(c.levels()).toString());row.setPriorityJson(QuyTacFixtures.JSON.valueToTree(c.priority()).toString());
        row.setTuitionJson(QuyTacFixtures.JSON.valueToTree(c.tuitionBasis()).toString());row.setTieJson(QuyTacFixtures.JSON.valueToTree(c.tiePolicy()).toString());
        row.setLastSlotRatio(new java.math.BigDecimal("0.5000000000"));row.setLastSlotMode("REMAINING_FUND");
        ReflectionTestUtils.setField(row,"id",7L);ReflectionTestUtils.setField(row,"version",new byte[]{0,0,0,0,0,0,0,1});
        when(repository.get(7)).thenReturn(row);when(repository.lock(7)).thenReturn(row);when(repository.soTiepTheo()).thenReturn(8);
        doAnswer(call->{var entity=(PhienQuyTac)call.getArgument(0);ReflectionTestUtils.setField(entity,"id",entity.getId()==null?8L:entity.getId());ReflectionTestUtils.setField(entity,"version",new byte[]{0,0,0,0,0,0,0,2});return null;}).when(repository).save(any());
    }
    @Test void HB_RULE_05_createUsesServerVersionAndRetainsFullTypedSnapshotWithAudit() throws Exception {
        var view=service.tao(QuyTacFixtures.commandV2(),actor);
        assertThat(view.body().id()).isEqualTo("8");assertThat(view.body().version()).isEqualTo(8);
        assertThat(view.body().status()).isEqualTo("draft");assertThat(view.body().usedAt()).isNull();
        assertThat(view.body().levels().A().tuitionMultiplier()).isEqualTo("1.5000");
        var event=org.mockito.ArgumentCaptor.forClass(NhatKyHocBongWriter.SuKien.class);verify(nhatKy).ghi(event.capture());
        assertThat(event.getValue().hanhDong()).isEqualTo("rule.created");assertThat(event.getValue().nguoiDungId()).isEqualTo(10);
        assertThat(event.getValue().duLieuTruoc()).isNull();assertThat(event.getValue().thoiDiem()).isEqualTo(OffsetDateTime.parse("2026-11-26T00:00:00Z"));
        assertThat(QuyTacFixtures.JSON.valueToTree(event.getValue().duLieuSau()).at("/calculation/tuitionBasis").textValue()).isEqualTo("ACTUAL_PAID_TUITION");
    }
    @Test void HB_RULE_06_updatePreservesBusinessVersionAndReturnsFreshTagAndBeforeAfter() {
        format2();var old=service.get(7);var body=QuyTacFixtures.bodyV2();body.put("legalBasis","SYN changed metadata");
        var next=service.capNhat(7,QuyTacValidator.command(body),old.etag(),actor);
        assertThat(next.body().version()).isEqualTo(7);assertThat(next.etag()).isNotEqualTo(old.etag());
        verify(repository,never()).soTiepTheo();verify(nhatKy).ghi(argThat(e->e.hanhDong().equals("rule.updated")&&e.duLieuTruoc()!=null&&e.duLieuSau()!=null));
    }
    @Test void HB_RULE_06_preconditionErrorsNeverPersistOrAudit() {
        for(String tag:new String[]{null,"*","W/\"v\"","\"a\", \"b\"","\"stale\""})assertThatThrownBy(()->service.capNhat(7,QuyTacFixtures.commandV2(),tag,actor)).isInstanceOf(HocBongFailure.class);
        verify(repository,never()).save(any());verify(nhatKy,never()).ghi(any());
    }
    @Test void HB_RULE_07_usedVersionRemainsImmutableAndItsUsageChangesRepresentationTag() {
        format2();var old=service.get(7);row.setStatus("used");ReflectionTestUtils.setField(row,"usedAt",OffsetDateTime.parse("2026-11-26T01:00:00Z"));
        var used=service.get(7);assertThat(used.body().usedAt()).isEqualTo("2026-11-26T01:00:00Z");assertThat(used.etag()).isNotEqualTo(old.etag());
        assertThatThrownBy(()->service.capNhat(7,QuyTacFixtures.commandV2(),used.etag(),actor)).hasMessage("RULE_VERSION_IN_USE");verify(repository,never()).save(any());
        service.kiemTraLuaChon(7,true,"CN");
    }
    @Test void HB_RULE_04_listKeepsRequestedPageAndTotalWithoutMutations() {
        format2();when(repository.list(2,2,10)).thenReturn(List.of(row));when(repository.count(2)).thenReturn(21L);
        var page=service.list(2,new int[]{2,10});assertThat(page.page()).isEqualTo(2);assertThat(page.size()).isEqualTo(10);assertThat(page.totalElements()).isEqualTo(21);assertThat(page.items()).extracting(QuyTacDtos.ReadModel::id).containsExactly("7");verify(repository,never()).save(any());
    }
    @Test void HB_RULE_09_auditFailureIsPropagatedForTransactionRollback() {
        doThrow(new IllegalStateException("synthetic audit failure")).when(nhatKy).ghi(any());
        assertThatThrownBy(()->service.tao(QuyTacFixtures.commandV2(),actor)).hasMessage("synthetic audit failure");
    }
    @Test void HB_RULE_11_corruptStoredJsonFailsClosedInsteadOfReturningUncheckedRules() {
        row.setConditionsJson("{}");assertThatThrownBy(()->service.get(7)).isInstanceOf(IllegalStateException.class);
    }
    private void format2(){
        var c=QuyTacFixtures.commandV2();row.setFormatVersion((byte)2);row.setDecisionNumber(c.decisionNumber());row.setLegalBasis(c.legalBasis());row.setEffectiveFrom(c.effectiveFrom());
        row.setConditionsJson(QuyTacFixtures.JSON.valueToTree(c.conditions()).toString());row.setLevelsJson(QuyTacFixtures.JSON.valueToTree(c.levels()).toString());
        var calc=QuyTacDtos.calculation();row.setPriorityJson(QuyTacFixtures.JSON.valueToTree(new QuyTacDtos.Priority(calc.levelOrder(),calc.rankingOrder(),calc.fallback())).toString());
        row.setTuitionJson(QuyTacFixtures.JSON.valueToTree(new QuyTacDtos.TuitionBasis(calc.tuitionBasis(),calc.rounding())).toString());row.setTieJson(null);row.setLastSlotRatio(null);row.setLastSlotMode(null);
    }
    @Test void HB_RF_ruleRepresentationBytesAndTagRemainStable() throws Exception {
        format2();var view=service.get(7);
        var bytes=QuyTacFixtures.JSON.writeValueAsBytes(view.body());
        assertThat(java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes))).isEqualTo("430a0a42dd4a94d465cc5782d46ce2a5a7507712b06ce5ef13b3d3084bb6a67b");
        assertThat(view.etag()).isEqualTo("\"3pyqA7Tr-fwsDsS_oFiZSh-pIZ4R07wcLSGyIyknZxA\"");
    }
    @Test void HB_RF_legacyRepresentationMatchesThePreRefactorDtoBytesAndTag() throws Exception {
        // Constants from the unmodified HEAD fbff436 RuleDtos in an isolated JVM, same Jackson classpath.
        var view=service.get(7);
        var bytes=QuyTacFixtures.JSON.writeValueAsBytes(view.body());
        assertThat(java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes)))
                .isEqualTo("12ee2f59639b16581abbb06c941a688a93e45b4bd3a1c8ad6efd81110a527675");
        assertThat(view.etag()).isEqualTo("\"Oat9dR8kan34isw5_eRXsDdUGUzgzd_23MlmmrGsAIk\"");
    }
    @Test void HB_RF_listDoesNotIssueAChildrenQueryForEachRow(){
        format2();when(repository.list(2,0,20)).thenReturn(List.of(row));when(repository.count(2)).thenReturn(1L);
        var page=service.list(2,new int[]{0,20});assertThat(page.items()).hasSize(1);
        assertThat(((QuyTacDtos.DetailV2)page.items().getFirst()).editable()).isTrue();
        verify(repository,never()).coPhienCon(anyLong());
        verify(repository).cacPhienCoCon(List.of(7L));
    }
    @Test void HB_RF_batchKeepsParentUsedAndEditableReasons(){
        format2();var child=new PhienQuyTac();org.springframework.beans.BeanUtils.copyProperties(row,child);ReflectionTestUtils.setField(child,"id",8L);
        var used=new PhienQuyTac();org.springframework.beans.BeanUtils.copyProperties(row,used);ReflectionTestUtils.setField(used,"id",9L);used.setStatus("used");
        when(repository.list(2,0,20)).thenReturn(List.of(row,child,used));when(repository.count(2)).thenReturn(3L);when(repository.cacPhienCoCon(List.of(7L,8L))).thenReturn(java.util.Set.of(7L));
        var items=service.list(2,new int[]{0,20}).items();
        assertThat(((QuyTacDtos.DetailV2)items.get(0)).lockReason()).isEqualTo("HAS_DESCENDANTS");assertThat(((QuyTacDtos.DetailV2)items.get(0)).editable()).isFalse();
        assertThat(((QuyTacDtos.DetailV2)items.get(1)).lockReason()).isNull();assertThat(((QuyTacDtos.DetailV2)items.get(1)).editable()).isTrue();
        assertThat(((QuyTacDtos.DetailV2)items.get(2)).lockReason()).isEqualTo("USED");assertThat(((QuyTacDtos.DetailV2)items.get(2)).editable()).isFalse();
        verify(repository).cacPhienCoCon(List.of(7L,8L));verify(repository,never()).coPhienCon(anyLong());
    }
    @Test void HB_RF_emptyPageDoesNotIssueChildrenQuery(){
        when(repository.list(2,5,20)).thenReturn(List.of());when(repository.count(2)).thenReturn(3L);
        var result=service.list(2,new int[]{5,20});assertThat(result.items()).isEmpty();assertThat(result.totalElements()).isEqualTo(3);
        verify(repository,never()).cacPhienCoCon(anyCollection());verify(repository,never()).coPhienCon(anyLong());
    }
    @Test void legacyReadsKeepMeaningButOldWritesAndRuleSelectionAreClosed(){
        var read=service.get(7);assertThat(((QuyTacDtos.Detail)read.body()).conditions().withinStandardDuration()).isTrue();
        assertThat(((QuyTacDtos.Detail)read.body()).lockReason()).isEqualTo("LEGACY_FORMAT");
        assertThatThrownBy(()->service.capNhat(7,QuyTacFixtures.commandV2(),read.etag(),actor)).hasMessage("LEGACY_RULE_REVIEW_REQUIRED");
        assertThatThrownBy(()->service.kiemTraLuaChon(7,false,"KHONG_LOC")).hasMessage("LEGACY_RULE_REVIEW_REQUIRED");verify(repository,never()).save(any());
    }
    @Test void secondRootAndParentWithChildrenFailBeforeSave(){
        when(repository.count(2)).thenReturn(1L);assertThatThrownBy(()->service.tao(QuyTacFixtures.commandV2(),actor)).hasMessage("RULE_ROOT_ALREADY_EXISTS");
        format2();when(repository.coPhienCon(7)).thenReturn(true);assertThatThrownBy(()->service.capNhat(7,QuyTacFixtures.commandV2(),service.get(7).etag(),actor)).hasMessage("RULE_HAS_DESCENDANTS");verify(repository,never()).save(any());
    }
    @Test void canonicalNoopKeepsTagAndAudit(){format2();var before=service.get(7);assertThat(service.capNhat(7,QuyTacFixtures.commandV2(),before.etag(),actor)).isEqualTo(before);verify(repository,never()).save(any());verify(nhatKy,never()).ghi(any());}
}
