package pbl6.ctsv.shared.files;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.transaction.PlatformTransactionManager;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Exercise the actual bounded multipart/PDF parser before persistence/provider calls. */
class ManagedPdfInputTest {
 final JdbcTemplate jdbc=mock(JdbcTemplate.class);final ManagedFiles files=new ManagedFiles(jdbc,new StaticListableBeanFactory().getBeanProvider(PrivateFileStorage.class),mock(PlatformTransactionManager.class));
 MockHttpServletRequest multipart(byte[] file,String disposition,String extra)throws IOException{var bytes=new ByteArrayOutputStream();bytes.write(("--b\r\nContent-Disposition: "+disposition+"\r\n\r\n").getBytes(StandardCharsets.UTF_8));bytes.write(file);bytes.write(("\r\n"+extra+"--b--\r\n").getBytes(StandardCharsets.UTF_8));var r=new MockHttpServletRequest();r.setContentType("multipart/form-data;boundary=b");r.setContent(bytes.toByteArray());return r;}
 void rejected(MockHttpServletRequest r,String code){assertThatThrownBy(()->files.upload("module:hoc_bong",UUID.randomUUID(),1,r)).hasMessage(code);verifyNoInteractions(jdbc);}
 @Test void filePartCannotExceedTenMillionBytes()throws Exception{rejected(multipart(new byte[10_000_001],"form-data;name=\"file\";filename=\"x.pdf\"",""),"FILE_TOO_LARGE");}
 @Test void declaredRequestOverCeilingIsRejectedBeforeInput(){var r=new MockHttpServletRequest();r.setContentType("multipart/form-data;boundary=b");r.setContent(new byte[10_065_537]);rejected(r,"FILE_TOO_LARGE");}
 @Test void fieldAndUnexpectedPartNameAreRejected()throws Exception{rejected(multipart(new byte[]{1},"form-data;name=\"file\"",""),"VALIDATION_ERROR");rejected(multipart(new byte[]{1},"form-data;name=\"other\";filename=\"x.pdf\"",""),"VALIDATION_ERROR");}
 @Test void secondPartAndInvalidPdfAreRejected()throws Exception{rejected(multipart(new byte[]{1},"form-data;name=\"file\";filename=\"x.pdf\"","--b\r\nContent-Disposition: form-data;name=\"extra\"\r\n\r\nx\r\n"),"VALIDATION_ERROR");rejected(multipart(new byte[]{1},"form-data;name=\"file\";filename=\"x.pdf\"",""),"PDF_INVALID");}
 @Test void nonMultipartMediaIsRejected(){var r=new MockHttpServletRequest();r.setContentType("application/pdf");rejected(r,"UNSUPPORTED_MEDIA_TYPE");}
 @Test void generatedPdfMustHaveAnExplicitModuleScope(){assertThatThrownBy(()->files.store("drl",UUID.randomUUID(),1,new byte[]{1},"x.pdf")).hasMessage("VALIDATION_ERROR");verifyNoInteractions(jdbc);}

 @Test void explicitRetryUploadsOnlyAfterMissingLookupAndSuccessfulClaim()throws Exception{
  var remote=mock(PrivateFileStorage.class);
  var service=new ManagedFiles(jdbc,new StaticListableBeanFactory(Map.of("storage",remote)).getBeanProvider(PrivateFileStorage.class),mock(PlatformTransactionManager.class));
  var operation=UUID.randomUUID();
  var key="ctsv-module-hoc_bong-"+operation+".pdf";
  var out=new ByteArrayOutputStream();
  try(var pdf=new org.apache.pdfbox.pdmodel.PDDocument()){
   pdf.addPage(new org.apache.pdfbox.pdmodel.PDPage());pdf.save(out);
  }
  var bytes=out.toByteArray();
  var hash=HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
  when(remote.cloud()).thenReturn("test");
  when(remote.publicId(anyString())).thenAnswer(i->i.getArgument(0));
  when(jdbc.queryForObject(anyString(),eq(Integer.class),anyString())).thenReturn(1);
  when(jdbc.queryForList(anyString(),eq(operation.toString()))).thenReturn(List.of(Map.of(
   "owner",1L,"cloud","test","objectKey",key,"size",bytes.length,"hash",hash,"kind","document")));
  String part="form-data;name=\"file\";filename=\"x.pdf\"";
  when(remote.find(key)).thenReturn(Optional.empty());
  assertThatThrownBy(()->service.upload("module:hoc_bong",operation,1,multipart(bytes,part,""))).hasMessage("FILE_UPLOAD_PENDING");
  verify(remote,never()).upload(anyString(),any(),anyLong());
  when(jdbc.update(contains("SET trang_thai='started'"),eq(operation.toString()))).thenReturn(0,1);
  when(remote.upload(eq(key),any(),eq((long)bytes.length))).thenReturn(new PrivateFileStorage.Asset("new",1));
  assertThatThrownBy(()->service.uploadOrRetryMissing("module:hoc_bong",operation,1,multipart(bytes,part,""))).hasMessage("FILE_UPLOAD_PENDING");
  when(remote.find(key)).thenThrow(FileProblem.unavailable()).thenReturn(Optional.of(new PrivateFileStorage.Asset("existing",1))).thenReturn(Optional.empty());
  assertThatThrownBy(()->service.uploadOrRetryMissing("module:hoc_bong",operation,1,multipart(bytes,part,""))).hasMessage("STORAGE_UNAVAILABLE");
  doThrow(FileProblem.integrity()).when(remote).download(eq("existing"),any(),anyLong());
  assertThatThrownBy(()->service.uploadOrRetryMissing("module:hoc_bong",operation,1,multipart(bytes,part,""))).hasMessage("FILE_INTEGRITY_FAILED");
  verify(remote,never()).upload(anyString(),any(),anyLong());
  assertThatThrownBy(()->service.uploadOrRetryMissing("module:hoc_bong",operation,2,multipart(bytes,part,""))).hasMessage("KEY_REUSED");
  when(jdbc.queryForObject(contains("INSERT dbo.tep_dinh_kem"),eq(Long.class),any(Object[].class))).thenReturn(42L);
  when(jdbc.update(contains("SET trang_thai='committed'"),eq(42L),eq("new"),eq(operation.toString()))).thenReturn(1);
  var stored=new FileMetadata.Stored(42L,1L,bytes.length,hash,"x.pdf","available","test","new","raw","authenticated",false);
  when(jdbc.query(contains("FROM dbo.tep_dinh_kem"),org.mockito.ArgumentMatchers.<org.springframework.jdbc.core.RowMapper<FileMetadata.Stored>>any(),eq(42L))).thenReturn(List.of(stored));
  var receipt=service.uploadOrRetryMissing("module:hoc_bong",operation,1,multipart(bytes,part,""));
  assertThat(receipt.file().id()).isEqualTo(42L);
  assertThat(receipt.file().ready()).isTrue();
  verify(remote).download(eq("new"),any(),eq((long)bytes.length));
  verify(remote).upload(eq(key),any(),eq((long)bytes.length));
 }
}
