package pbl6.ctsv.hocbong.web;

import java.io.IOException;
import org.springframework.http.*;
import org.springframework.http.converter.AbstractHttpMessageConverter;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.web.context.request.*;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.banxuat.service.BanXuatExcel;

/** Converter-managed disk stream lets shared AUTHZ advice add revision headers before bytes. */
public final class BanXuatExcelHttpConverter extends AbstractHttpMessageConverter<BanXuatExcel.TepTam> {
 private static final String CLEANUP=BanXuatExcelHttpConverter.class.getName()+".FILE";
 public BanXuatExcelHttpConverter(){super(MediaType.parseMediaType(BanXuatExcel.CONTENT_TYPE));}
 protected boolean supports(Class<?> type){return BanXuatExcel.TepTam.class.isAssignableFrom(type);}
 protected BanXuatExcel.TepTam readInternal(Class<? extends BanXuatExcel.TepTam> type,HttpInputMessage input){throw new UnsupportedOperationException("Excel downloads are write-only");}
 public static void onCompletion(BanXuatExcel.TepTam file){
  var attributes=RequestContextHolder.currentRequestAttributes();attributes.setAttribute(CLEANUP,file,RequestAttributes.SCOPE_REQUEST);
  attributes.registerDestructionCallback(CLEANUP,()->{try{file.close();}catch(IOException e){throw new java.io.UncheckedIOException(e);}},RequestAttributes.SCOPE_REQUEST);
 }
 protected void writeInternal(BanXuatExcel.TepTam file,HttpOutputMessage output)throws IOException{
  try(file){file.saoChep(output.getBody());}
  catch(IOException failure){
   if(output instanceof ServletServerHttpResponse servlet&&!servlet.getServletResponse().isCommitted()){
    servlet.getServletResponse().reset();throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");
   }
   throw failure;
  }finally{
   var attributes=RequestContextHolder.getRequestAttributes();if(attributes!=null)attributes.removeAttribute(CLEANUP,RequestAttributes.SCOPE_REQUEST);
  }
 }
}
