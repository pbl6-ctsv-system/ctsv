package pbl6.ctsv.mghp.config;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.shared.ca.CaDutClient;
import pbl6.ctsv.shared.ca.CaFailure;
import pbl6.ctsv.mghp.repository.signing.SigningRepository;

@Component
@ConditionalOnProperty(name = "ctsv.mghp.signing.enabled", havingValue = "true")
public class SigningOptions {

    public record Signer(long user, String role, String email, String authority) {
    }

    public record Plan(String mode, long provider, UUID category, List<Signer> signers) {
    }

    public final Environment env;

    private final SigningRepository repository;

    public SigningOptions(Environment env, SigningRepository repository) {
        this.repository = repository;
        this.env = env;
    }

    public String value(String key) {
        String v = env.getProperty("ctsv.mghp.signing." + key);
        if (v == null || v.isBlank())
            throw new IntakeProblem(503, "SIGNING_CONFIGURATION_REQUIRED", "request");
        return v.strip();
    }

    public Plan plan(boolean minutes) {
        String mode = value("mode");
        if (!Set.of("TEST", "PRODUCTION").contains(mode))
            throw new IntakeProblem(503, "SIGNING_CONFIGURATION_REQUIRED", "request");
        try {
            var first = signer(minutes ? "minutes-first" : "decision-first", minutes ? "chuyen_vien" : "pho_phong");
            var last = signer("last", "pho_hieu_truong");
            if (first.user() == last.user() || first.email().equals(last.email()))
                throw new IllegalArgumentException();
            return new Plan(mode, Long.parseLong(value("provider-id")), UUID.fromString(value("category-id")),
                    List.of(first, last));
        }
        catch (IllegalArgumentException | CaFailure e) {
            throw new IntakeProblem(503, "SIGNING_CONFIGURATION_REQUIRED", "request");
        }
    }

    public Signer signer(String key, String role) {
        long user = Long.parseLong(value(key + ".user-id"));
        String email = CaDutClient.email(repository.signerEmail(user));
        if (user < 1)
            throw new IllegalArgumentException();
        return new Signer(user, role, email, value(key + ".authority-reference"));
    }

    public Map<String, List<String>> monitoredSigners() {
        var grouped = new LinkedHashMap<String, List<String>>();
        for (boolean minutes : List.of(true, false))
            for (var signer : plan(minutes).signers()) {
                var uses = grouped.computeIfAbsent(signer.email(), key -> new ArrayList<>());
                if (!uses.contains(signer.role()))
                    uses.add(signer.role());
            }
        return grouped;
    }

}
