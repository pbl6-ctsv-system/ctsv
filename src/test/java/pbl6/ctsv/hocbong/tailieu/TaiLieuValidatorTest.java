package pbl6.ctsv.hocbong.tailieu;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import pbl6.ctsv.hocbong.tailieu.validation.TaiLieuValidator;
import static org.assertj.core.api.Assertions.*;

class TaiLieuValidatorTest {
 final ObjectMapper json=new ObjectMapper();
 String create(String scope){return "{\"type\":\"DANH_SACH_KET_QUA\",\"scope\":"+scope+",\"fileId\":\"42\",\"sha256\":\""+"a".repeat(64)+"\"}";}
 @ParameterizedTest @ValueSource(strings={"{\"kind\":\"round\"}","{\"kind\":\"group\",\"groupId\":\"5\"}","{\"kind\":\"national-major\",\"nationalMajorId\":\"6\"}","{\"kind\":\"programme\",\"groupId\":\"5\",\"programmeId\":\"7\"}"})
 void acceptsOnlyDefinedScopeShapes(String scope)throws Exception{var value=TaiLieuValidator.create(json.readTree(create(scope)));assertThat(value.fileId()).isEqualTo(42);assertThat(value.sha256()).isEqualTo("a".repeat(64));}
 @ParameterizedTest @ValueSource(strings={"{}","[]","{\"kind\":\"group\"}","{\"kind\":\"group\",\"groupId\":5}","{\"kind\":\"group\",\"groupId\":\"05\"}","{\"kind\":\"group\",\"groupId\":\"0\"}","{\"kind\":\"round\",\"groupId\":\"5\"}","{\"kind\":\"programme\",\"programmeId\":\"7\"}","{\"kind\":\"all\"}","{\"kind\":\"group\",\"internalMajorId\":\"5\"}"})
 void rejectsUntrustedScopeAndLegacyDomainIds(String scope)throws Exception{var node=json.readTree(create(scope));assertThatThrownBy(()->TaiLieuValidator.create(node)).hasMessage("VALIDATION_ERROR");}
 @Test void minutesAlwaysCoverTheWholeRun()throws Exception{var body=json.readTree(create("{\"kind\":\"group\",\"groupId\":\"5\"}").replace("DANH_SACH_KET_QUA","BIEN_BAN_HOI_DONG"));assertThatThrownBy(()->TaiLieuValidator.create(body)).hasMessage("VALIDATION_ERROR");}
 @Test void replacementCannotChangeScopeOrTypeAndHashIsExact()throws Exception{
  var body=json.createObjectNode().put("fileId","42").put("sha256","a".repeat(64));assertThat(TaiLieuValidator.replace(body).fileId()).isEqualTo(42);
  for(String value:new String[]{"A".repeat(64),"a".repeat(63),"a".repeat(65)," a".repeat(32)}){var wrong=body.deepCopy().put("sha256",value);assertThatThrownBy(()->TaiLieuValidator.replace(wrong)).hasMessage("VALIDATION_ERROR");}
  body.put("type","BIEN_BAN_HOI_DONG");assertThatThrownBy(()->TaiLieuValidator.replace(body)).hasMessage("VALIDATION_ERROR");
 }
}
