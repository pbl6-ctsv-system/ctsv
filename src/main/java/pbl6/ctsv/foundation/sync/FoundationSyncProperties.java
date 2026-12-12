package pbl6.ctsv.foundation.sync;
import java.net.URI;
import java.nio.file.Path;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("foundation.resources")
public record FoundationSyncProperties(long sourceSystemId,URI baseUrl,String serviceKey,
        String expectedDatabase,String expectedInstance,String resource,@DefaultValue("false") boolean runOnStartup,
        @DefaultValue("SYNC") Operation operation, Path reviewFile) {
    public enum Operation { SYNC, PREVIEW, CONFIRMED }

    public FoundationSyncProperties {
        if(sourceSystemId<1||baseUrl==null||serviceKey==null||serviceKey.isBlank()||expectedDatabase==null||expectedDatabase.isBlank()||expectedInstance==null||expectedInstance.isBlank())
            throw new IllegalArgumentException("Explicit SIS source/credential/target required");
        FoundationResourceCatalog.resource(resource);
        if (operation != Operation.SYNC && (!runOnStartup || !"units".equals(resource) || reviewFile == null)
                || operation == Operation.SYNC && reviewFile != null) {
            throw new IllegalArgumentException("Review requires an explicit units operation and file");
        }
    }
    @Override public String toString(){return "FoundationSyncProperties[resource="+resource+",sourceSystemId="+sourceSystemId+",serviceKey=REDACTED]";}
}
