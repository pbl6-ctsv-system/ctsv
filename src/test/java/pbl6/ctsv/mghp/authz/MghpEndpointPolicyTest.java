package pbl6.ctsv.mghp.authz;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.web.bind.annotation.RequestMapping;
import pbl6.ctsv.mghp.validator.authz.MghpEndpointPolicy;
import static org.junit.jupiter.api.Assertions.*;


/** Route inventory is checked against actual handler annotations, not a hand-copied passing list. */
class MghpEndpointPolicyTest {
    @Test void everyBusinessHandlerHasAnExplicitPolicy() throws Exception {
        int count = 0;
        var source = Path.of("src/main/java");
        try (var files = Files.walk(source.resolve("pbl6/ctsv/mghp"))) {
            for (var file : files.filter(path -> path.getFileName().toString().endsWith("Controller.java")).toList()) {
                String typeName = source.relativize(file).toString().replace('\\', '.').replace('/', '.').replaceAll("\\.java$", "");
                var type = Class.forName(typeName);
                var root=AnnotatedElementUtils.findMergedAnnotation(type,RequestMapping.class);
                var prefixes=root==null||root.value().length==0?new String[]{""}:root.value();
                for (var method : type.getDeclaredMethods()) {
                    if (!AnnotatedElementUtils.hasAnnotation(method, RequestMapping.class)) continue;
                    var mapping=AnnotatedElementUtils.findMergedAnnotation(method,RequestMapping.class);
                    var suffixes=mapping.value().length==0?new String[]{""}:mapping.value();
                    for(var prefix:prefixes)for(var suffix:suffixes){String path=prefix+suffix;assertTrue(path.startsWith("/api/ctsv/mghp/{mghpArea:quan-ly|ca-nhan}")||path.startsWith("/api/ctsv/mghp/quan-ly/")||path.startsWith("/api/ctsv/mghp/ca-nhan/")||path.startsWith("/api/ctsv/nen-tang/quan-tri/ky-so/mghp"),()->"Handler outside the canonical entry filter: "+path);}
                    assertTrue(MghpEndpointPolicy.find(type.getSimpleName(), method.getName()).isPresent(),
                            () -> "Missing policy: " + type.getSimpleName() + "." + method.getName());
                    count++;
                }
            }
        }
        assertEquals(149, count, "145 existing handlers + 4 scoped PDF/operation handlers");
    }

    @Test void unknownHandlerIsNotAuthorizedByControllerOrVerbFallback() {
        assertTrue(MghpEndpointPolicy.find("ApplicationController", "unreviewedNewCommand").isEmpty());
        assertTrue(MghpEndpointPolicy.find("UnregisteredController", "read").isEmpty());
    }

    @Test void studentSubmissionCannotBeUsedFromManagementArea() {
        var initial = MghpEndpointPolicy.find("ApplicationController", "initial").orElseThrow();
        assertTrue(initial.managementPermissions().isEmpty());
        assertEquals("mghp.self.interact", initial.personalPermission());
    }

    @Test void publishingIsNotAuthorizedByDecisionReadOrStudentIdentity() {
        var publish = MghpEndpointPolicy.find("PublicationController", "publish").orElseThrow();
        assertEquals(Set.of("mghp.decision.publish"), publish.managementPermissions());
        assertNull(publish.personalPermission());
    }

    @Test void sharedSigningHandlerStillRequiresExplicitSigningPermission() {
        var sign = MghpEndpointPolicy.find("SigningController", "sign").orElseThrow();
        assertEquals(Set.of("mghp.signing.sign"), sign.managementPermissions());
        assertNull(sign.personalPermission());
    }

    @Test void crossScopeDetailHasIndependentPermissionsNotARoleName() {
        var detail = MghpEndpointPolicy.find("ApplicationController", "detail").orElseThrow();
        assertEquals(Set.of("mghp.record.read"), detail.managementPermissions());
        assertEquals("mghp.self.read", detail.personalPermission());
    }

    @Test void technicalSigningSupportIsPlatformPermissionNotAMghpBusinessGrant() {
        for (var controller : Set.of("SigningSupportController", "SigningCertificateController")) {
            var rule = MghpEndpointPolicy.find(controller, "read").orElseThrow();
            assertEquals("ctsv.signing.support", rule.platformPermission());
            assertTrue(rule.managementPermissions().isEmpty());
            assertNull(rule.personalPermission());
        }
    }
}
