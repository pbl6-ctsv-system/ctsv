package pbl6.ctsv.mghp.application;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess.Identity;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.mghp.authz.*;
import pbl6.ctsv.mghp.service.authz.MghpAuthorization;
import pbl6.ctsv.mghp.repository.intake.MghpFileBindings;
import pbl6.ctsv.mghp.service.intake.MghpFiles;
import pbl6.ctsv.mghp.service.signing.SigningAccess;
import pbl6.ctsv.shared.files.ManagedFiles;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;


class MghpFilesTest {
 final ManagedFiles storage=mock(ManagedFiles.class);
 final MghpFileBindings bindings=mock(MghpFileBindings.class);
 final MghpAuthorization permissions=mock(MghpAuthorization.class);
 @SuppressWarnings("unchecked") final ObjectProvider<SigningAccess> signing=mock(ObjectProvider.class);
 final MghpFiles files=new MghpFiles(storage,bindings,permissions,signing);
 final Identity staff=new Identity(4L,null,mock(AuthAccess.Principal.class));
 final Identity student=new Identity(4L,11L,staff.principal());
 void stored(String scope,boolean bound){when(storage.describeScoped(9L)).thenReturn(new ManagedFiles.Scoped(new ManagedFiles.Info(9L,4L,"x.pdf",10L,"a".repeat(64),true),scope,bound));}
 @Test void foreignModuleCannotBeReadEvenByUploader(){stored("module:hoc_bong",true);assertFalse(files.canRead(9L,staff));verifyNoInteractions(bindings,permissions);}
 @Test void platformAdminWithoutBusinessPermissionCannotReadStudentPdf(){stored(null,true);when(bindings.facts(9L,null)).thenReturn(new MghpFileBindings.Facts(true,false,false,false,false,false));assertEquals(false,files.legacyDecision(9L,staff).orElseThrow());}
 @Test void recordReadPermissionAllowsOnlyMghpDossierBinding(){stored(null,true);when(bindings.facts(9L,null)).thenReturn(new MghpFileBindings.Facts(true,false,false,false,false,false));when(permissions.canManagement(4L,"mghp.record.read")).thenReturn(true);assertTrue(files.canRead(9L,staff));}
 @Test void otherStudentGetsUniformNotFoundBeforeDynamicPermission(){stored("module:mghp",true);when(bindings.facts(9L,11L)).thenReturn(new MghpFileBindings.Facts(true,false,false,false,false,false));var failure=assertThrows(pbl6.ctsv.mghp.HandlerException.AuthorizationFailure.class,()->files.requireOwned(9L,new UserIdentity(4L,11L,null)));assertEquals(404,failure.status());verifyNoInteractions(permissions);}
 @Test void ownBoundEvidenceCanBeReadWithoutManagementPermission(){stored("module:mghp",true);when(bindings.facts(9L,11L)).thenReturn(new MghpFileBindings.Facts(true,true,false,false,false,false));assertTrue(files.canRead(9L,student));verify(permissions).requirePersonalPermission(new UserIdentity(4L,11L,null),"mghp.self.read");}
 @Test void arbitraryBoundFileNeverFallsBackToItsUploader(){stored("module:mghp",true);when(bindings.facts(9L,null)).thenReturn(new MghpFileBindings.Facts(false,false,false,false,false,false));assertFalse(files.canRead(9L,staff));}
}
