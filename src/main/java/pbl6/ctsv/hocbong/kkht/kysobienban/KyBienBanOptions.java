package pbl6.ctsv.hocbong.kkht.kysobienban;

import java.util.UUID;
import org.springframework.core.env.Environment;
import pbl6.ctsv.hocbong.exception.HocBongFailure;

/** Configuration shared by scholarship signing workflows. */
public final class KyBienBanOptions {
    private final Environment env;
    public KyBienBanOptions(Environment env) { this.env=env; }
    public UUID category() {
        try {
            if(!env.getProperty("ctsv.hocbong.signing.enabled",Boolean.class,true))throw new IllegalArgumentException();
            return UUID.fromString(env.getProperty("ctsv.hocbong.signing.category-id",env.getProperty("ctsv.mghp.signing.category-id","")));
        } catch(IllegalArgumentException e) { throw new HocBongFailure(503,"SIGNING_CONFIGURATION_REQUIRED"); }
    }
    public boolean configured() { try { category();return true; }catch(HocBongFailure e){return false;} }
    public boolean workerEnabled() { return env.getProperty("ctsv.hocbong.signing.worker.enabled",Boolean.class,true); }
}
