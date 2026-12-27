package pbl6.ctsv.shcn.shared.access;

import java.nio.file.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

/** Catalogue guard/contract checks, not SQL Server execution. */
class ShcnSecretaryCatalogTest {
 @Test void SK02_migrationAddsOnlyTheScopedCanonicalPermissionAndPreservesRevocations()throws Exception {
  String sql=Files.readString(Path.of("src/main/resources/db/migration/V141__shcn_secretary_authz_permission.sql"));
  assertThat(sql).contains("V135 through V140","shcn.baoCaoKhoa.manage","N'SHCN',0,0,1","N'SUY_DIEN_DONG'","N'DON_VI'","FROM @added","catalog_version=@version+1","sys.sp_getapplock");
  assertThat(sql).doesNotContain("INSERT dbo.phan_quyen_nguoi_dung","INSERT dbo.TaiKhoan","INSERT dbo.vai_tro(","UPDATE dbo.quyen","UPDATE dbo.vai_tro_quyen");
 }
}
