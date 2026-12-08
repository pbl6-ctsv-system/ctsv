package pbl6.ctsv.hocbong.kkht.xet;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.hocbong.kkht.xet.service.ChinhSachThuLai;
import static org.assertj.core.api.Assertions.*;
class ChinhSachThuLaiTest {
 @Test void backoffCapsEvenWithTenAttempts(){var p=new ChinhSachThuLai(1,10,120,30,1800);assertThat(p.choGiay(1)).isEqualTo(5);for(int i=2;i<=10;i++)assertThat(p.choGiay(i)).isEqualTo(30);}
 @Test void rejectsInvalidPolicy(){assertThatThrownBy(()->new ChinhSachThuLai(1,11,120,30,1800)).isInstanceOf(IllegalArgumentException.class);assertThatThrownBy(()->new ChinhSachThuLai(1,3,30,30,1800)).isInstanceOf(IllegalArgumentException.class);}
 @Test void deploymentFactoryValidatesConfiguredMaxAttempts(){var config=new pbl6.ctsv.hocbong.kkht.xet.config.LanXetConfiguration();assertThat(config.chinhSachThuLai(10,120,30,1800).maxAttempts()).isEqualTo(10);assertThatThrownBy(()->config.chinhSachThuLai(0,120,30,1800)).isInstanceOf(IllegalArgumentException.class);}
}
