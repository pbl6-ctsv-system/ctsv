package pbl6.ctsv.hocbong.tailieu;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.hocbong.access.*;
import pbl6.ctsv.hocbong.api.*;
import pbl6.ctsv.hocbong.kkht.phamvi.repository.PhamViRepository;
import pbl6.ctsv.hocbong.kkht.xet.repository.LanXetRepository;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import pbl6.ctsv.hocbong.tailieu.config.TaiLieuConfiguration;
import pbl6.ctsv.hocbong.tailieu.service.TaiLieuService;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class TaiLieuConfigurationTest {
 @Test void configurationStartsWithoutStorageOrFilesAndExposesOnlyInternalBoundaries(){
  try(var context=new AnnotationConfigApplicationContext()){
   context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("provider-off",Map.of("ctsv.foundation.enabled","true")));
   context.registerBean(EntityManager.class,()->mock(EntityManager.class));context.registerBean(JdbcTemplate.class,()->mock(JdbcTemplate.class));
   context.registerBean(LanXetRepository.class,()->mock(LanXetRepository.class));context.registerBean(PhamViRepository.class,()->mock(PhamViRepository.class));
   context.registerBean(NhatKyHocBongWriter.class,()->mock(NhatKyHocBongWriter.class));context.registerBean(FoundationAuthzPort.class,()->mock(FoundationAuthzPort.class));context.registerBean(ObjectMapper.class,()->new ObjectMapper());
   context.register(TaiLieuConfiguration.class);context.refresh();
   assertThat(context.getBean(TaiLieuHocBongAccess.class)).isSameAs(context.getBean(TaiLieuService.class));assertThat(context.getBean(TepHocBongReference.class)).isSameAs(context.getBean(TaiLieuService.class));
  }
 }
 @Test void documentActionsRequireDecisionCapabilityAndMutableDocumentState(){
  var json=new ObjectMapper();var draft=json.createObjectNode().put("state","draft");draft.putObject("version");var locked=draft.deepCopy().put("state","locked");String path="/api/ctsv/hoc-bong/quan-ly/kkht/dot-xet/1/lan-xet/2/tai-lieu/3";
  assertThat(HocBongActionPolicy.actions(Set.of(QuyenHocBong.READ,QuyenHocBong.MANAGE),path,draft,HocBongActionPolicy.State.NONE)).doesNotContain("document.replace");
  assertThat(HocBongActionPolicy.actions(Set.of(QuyenHocBong.READ,QuyenHocBong.DECISION),path,draft,HocBongActionPolicy.State.NONE)).contains("document.replace");
  assertThat(HocBongActionPolicy.actions(Set.of(QuyenHocBong.READ,QuyenHocBong.DECISION),path,locked,HocBongActionPolicy.State.NONE)).doesNotContain("document.replace");
 }
}
