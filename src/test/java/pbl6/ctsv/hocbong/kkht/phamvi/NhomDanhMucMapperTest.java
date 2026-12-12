package pbl6.ctsv.hocbong.kkht.phamvi;
import java.util.*;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.dto.NhomCtdtDtos.*;
import pbl6.ctsv.hocbong.kkht.phamvi.dto.PhamViNhomDtos.*;
import pbl6.ctsv.hocbong.kkht.phamvi.mapper.NhomDanhMucMapper;
import static org.assertj.core.api.Assertions.*;
/** The old automatic cohort/internal-major mapper is retired by NCTDT. */
class NhomDanhMucMapperTest {
 static ChiTiet configured(int revision,boolean deleted){return new ChiTiet("20","SYN Group","1","K24",2024,"100","F","Faculty","10","Q","National",revision,deleted,!deleted,null,true,List.of(new ChuongTrinh("30","A","A","CN","2","2410"),new ChuongTrinh("31","B","B","KS","2","2410")),new SoDu("21","2510","Term","0"));}
 @Test void usesOnlyTheExplicitMembersAndKeepsBothNationalMajorAndGroupIdentities(){var g=new NhomDanhMucMapper().map(configured(1,false),1);assertThat(g.groupId()).isEqualTo("20");assertThat(g.nationalMajorId()).isEqualTo("10");assertThat(g.programmes()).extracting(ChuongTrinh::id).containsExactly("30","31");assertThat(g.membershipChanged()).isFalse();}
 @Test void selectedAndCurrentRevisionsRemainDistinct(){var g=new NhomDanhMucMapper().map(configured(3,false),1);assertThat(g.membershipRevision()).isEqualTo(1);assertThat(g.currentMembershipRevision()).isEqualTo(3);assertThat(g.membershipChanged()).isTrue();}
 @Test void deletionAlwaysWarnsEvenIfRevisionMatches(){assertThat(new NhomDanhMucMapper().map(configured(2,true),2).membershipChanged()).isTrue();}
}
