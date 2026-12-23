package pbl6.ctsv.mghp.application;

import java.util.*;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.validator.publication.PublicationRules;
import static org.assertj.core.api.Assertions.*;


class PublicationRulesTest {
 final String a="a".repeat(64),b="b".repeat(64),c="c".repeat(64),dataset="d".repeat(64);
 PublicationRules.StepProof step(int n,String role,long user,String input,String output){return new PublicationRules.StepProof(n,role,user,100+n,input,output,"valid",true,true);}
 PublicationRules.DocumentProof doc(String type){return new PublicationRules.DocumentProof(1,type,dataset,true,"completed",a,List.of(step(1,type.equals("bien_ban")?"chuyen_vien":"pho_phong",11,a,b),step(2,"pho_hieu_truong",12,b,c)),true);}
 @Test void twoStepsBindExactDatasetOrderOwnersAndStoredOutputChain(){assertThat(PublicationRules.ready(doc("bien_ban"),dataset)).isTrue();assertThat(PublicationRules.ready(doc("quyet_dinh"),dataset)).isTrue();var good=doc("quyet_dinh");for(String missing:Arrays.asList(null,""))assertThat(PublicationRules.ready(new PublicationRules.DocumentProof(1,"quyet_dinh",missing,true,"completed",a,good.steps(),true),missing)).isFalse();}
 @Test void noFlagsOrWrongDatasetCanStandInForMissingEvidence(){var good=doc("quyet_dinh");assertThat(PublicationRules.ready(good,a)).isFalse();assertThat(PublicationRules.ready(new PublicationRules.DocumentProof(1,"quyet_dinh",dataset,true,"completed",a,List.of(),true),dataset)).isFalse();assertThat(PublicationRules.ready(new PublicationRules.DocumentProof(1,"quyet_dinh",dataset,false,"completed",a,good.steps(),true),dataset)).isFalse();}
 @Test void wrongRoleSameUserWrongChainOrMissingAckBlocks(){var good=doc("quyet_dinh");for(var steps:List.of(List.of(step(1,"chuyen_vien",11,a,b),step(2,"pho_hieu_truong",12,b,c)),List.of(step(1,"pho_phong",11,a,b),step(2,"pho_hieu_truong",11,b,c)),List.of(step(1,"pho_phong",11,a,b),step(2,"pho_hieu_truong",12,a,c))))assertThat(PublicationRules.ready(new PublicationRules.DocumentProof(1,"quyet_dinh",dataset,true,"completed",a,steps,true),dataset)).isFalse();assertThat(PublicationRules.ready(new PublicationRules.DocumentProof(1,"quyet_dinh",dataset,true,"completed",a,good.steps(),false),dataset)).isFalse();}
 @Test void projectionNeverMovesBackOrAcceptsConflictingSameRevision(){assertThat(PublicationRules.applyProjection(2,a,1,b)).isFalse();assertThat(PublicationRules.applyProjection(2,a,2,a)).isFalse();assertThat(PublicationRules.applyProjection(1,a,2,b)).isTrue();assertThatThrownBy(()->PublicationRules.applyProjection(2,a,2,b)).isInstanceOf(IntakeProblem.class);}
 @Test void publicationReplayMustBeSameCommand(){assertThat(PublicationRules.sameCommand("CB-1",null,"CB-1",null)).isTrue();assertThat(PublicationRules.sameCommand("CB-1","old","CB-1","new")).isFalse();assertThat(PublicationRules.sameCommand("CB-1",null,"CB-2",null)).isFalse();}
}
