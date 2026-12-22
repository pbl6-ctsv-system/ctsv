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
}
