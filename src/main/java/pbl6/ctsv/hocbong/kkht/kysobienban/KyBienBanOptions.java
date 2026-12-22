package pbl6.ctsv.hocbong.kkht.kysobienban;

import java.util.UUID;
import org.springframework.core.env.Environment;
import pbl6.ctsv.hocbong.exception.HocBongFailure;

/** Owner-approved trial mapping E/C/E. It never mutates a CTSV account or business role. */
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
    public UUID certificate(int order) {
        String suffix=order==2?"C":"E";
        String value=env.getProperty("CA_DUT_SIGNER_"+suffix+"_CERTIFICATE_ID");
        if(value==null||value.isBlank())return null;
        try{return UUID.fromString(value);}catch(IllegalArgumentException e){throw new HocBongFailure(503,"SIGNING_CONFIGURATION_REQUIRED");}
    }
}
