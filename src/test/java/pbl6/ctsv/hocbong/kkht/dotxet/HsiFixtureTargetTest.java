package pbl6.ctsv.hocbong.kkht.dotxet;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class HsiFixtureTargetTest {
    @Test void setupPreservesExplicitDatabaseBeforeAnyFixtureCanBeWritten() {
        var fixture=new HsiDuLieuSqlIT();
        var sentinel=new IllegalStateException("EXPLICIT_TEST_TARGET");
        var selected=new ChuanBiDotXetSqlIT(){
            @Override javax.sql.DataSource database(){throw sentinel;}
        };
        fixture.groups.db=selected;
        try {
            assertThatThrownBy(fixture::setup).isSameAs(sentinel);
            assertThat(fixture.db()).isSameAs(selected);
        } finally {fixture.close();}
    }
}
