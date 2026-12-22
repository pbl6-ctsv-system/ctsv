package pbl6.ctsv.mghp.application;
import java.util.*;
import org.springframework.stereotype.Component;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import pbl6.ctsv.shared.ca.*;
import pbl6.ctsv.shared.ca.CaProviderDtos.Receipt;
import pbl6.ctsv.shared.files.ManagedFiles;

@Component @ConditionalOnProperty(name="ctsv.mghp.signing.enabled",havingValue="true")
class SigningArtifacts {
 final ManagedFiles files;
 SigningArtifacts(ManagedFiles files){this.files=files;}
 ManagedFiles.Info store(UUID operation,long actor,byte[] input,byte[] output,Receipt receipt,String name){
  return store(operation,actor,input,output,receipt,name,()->{});
 }
 ManagedFiles.Info store(UUID operation,long actor,byte[] input,byte[] output,Receipt receipt,String name,Runnable verified){
  CaSignedPdf.verify(input,output,receipt);
  verified.run();return files.store(operation,actor,output,name);
 }
}
