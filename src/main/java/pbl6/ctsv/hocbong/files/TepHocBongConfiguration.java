package pbl6.ctsv.hocbong.files;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.foundation.api.FoundationRoleAccess;
import pbl6.ctsv.hocbong.api.TepHocBongReference;
import pbl6.ctsv.shared.files.FileReadPolicy;
import pbl6.ctsv.shared.files.ManagedFiles;

@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
public class TepHocBongConfiguration {
 @Bean TepHocBongService tepHocBongService(AuthAccess auth,FoundationAccess identity,FoundationRoleAccess roles,ObjectProvider<ManagedFiles> files,ObjectProvider<TepHocBongReference> references,PlatformTransactionManager manager,pbl6.ctsv.foundation.api.FoundationAuthzPort authz){return new TepHocBongService(auth,identity,roles,files,references,manager,authz);}
 @Bean FileReadPolicy tepHocBongReadPolicy(TepHocBongService files){return new FileReadPolicy(){public String scope(){return TepHocBongService.SCOPE;}public boolean canRead(long id,FoundationAccess.Identity identity){return files.canRead(id,identity);}};}
}
