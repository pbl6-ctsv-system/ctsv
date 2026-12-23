package pbl6.ctsv.shared.files;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import static org.mockito.Mockito.*;import static org.junit.jupiter.api.Assertions.*;
class ManagedBindingScopeTest {
 final FileReadPolicy other=mock(FileReadPolicy.class);
 final StaticListableBeanFactory beans=new StaticListableBeanFactory(java.util.Map.of("foreign",other));
 final JdbcTemplate jdbc=mock(JdbcTemplate.class);
 final ManagedFiles files=spy(new ManagedFiles(jdbc,beans.getBeanProvider(PrivateFileStorage.class),mock(PlatformTransactionManager.class),beans.getBeanProvider(FileReadPolicy.class)));
 void stored(String scope){doReturn(new ManagedFiles.Scoped(new ManagedFiles.Info(8,3L,"owned.pdf",20,"a".repeat(64),true),scope,false)).when(files).describeScoped(8);}
 @Test void scopeLabelCannotMoveAFileBetweenModules(){stored("module:hoc_bong");assertEquals(404,assertThrows(FileProblem.class,()->files.requireBindingScope("module:mghp",8)).status());}
 @Test void legacyForeignBindingCannotBeLaunderedByItsUploader(){stored(null);when(other.ownsLegacy(8)).thenReturn(true);assertEquals(404,assertThrows(FileProblem.class,()->files.requireBindingScope("module:mghp",8)).status());verify(other,never()).canRead(anyLong(),any());}
 @Test void archivedForeignPreviewRemainsForeignAfterItsCurrentRootPointerChanges(){
  stored(null);
  when(other.ownsLegacy(8)).thenReturn(false);
  when(jdbc.queryForObject(contains("v.tep_goc_id"),eq(Boolean.class),
          eq(8L),eq("MGHP"),eq(8L),eq("MGHP"),eq(8L),eq(8L),eq("MGHP"))).thenReturn(true);
  assertEquals(404,assertThrows(FileProblem.class,()->files.requireBindingScope("module:mghp",8)).status());
 }
 @Test void unboundLegacyUploadRemainsCompatible(){stored(null);assertDoesNotThrow(()->files.requireBindingScope("module:mghp",8));}
 @Test void ownModuleLegacyBindingRemainsCompatible(){stored(null);when(other.scope()).thenReturn("module:mghp");when(other.ownsLegacy(8)).thenReturn(true);assertDoesNotThrow(()->files.requireBindingScope("module:mghp",8));}
}
