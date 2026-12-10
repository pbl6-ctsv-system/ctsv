package pbl6.ctsv.hocbong.kkht.xet;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.hocbong.kkht.xet.validation.KetQuaValidator;
import static org.assertj.core.api.Assertions.*;
class KetQuaValidatorTest {
 @Test void nameSearchIsOptionalTrimmedAndNfc(){assertThat(KetQuaValidator.tenTimKiem(null)).isNull();assertThat(KetQuaValidator.tenTimKiem("   ")).isNull();assertThat(KetQuaValidator.tenTimKiem("  Nguyễn Tiến  ")).isEqualTo("Nguyễn Tiến");}
 @Test void vietnameseNamesIgnoreCaseAccentsAndRepeatedSpaces(){assertThat(KetQuaValidator.chuanHoaTen("  ĐẶNG   THỊ ÁNH ")).isEqualTo("dang thi anh");assertThat(KetQuaValidator.chuanHoaTen(null)).isEmpty();}
 @Test void searchPreservesLiteralWildcardAndQuoteCharacters(){assertThat(KetQuaValidator.chuanHoaTen("%_[] O'NEIL")).isEqualTo("%_[] o'neil");assertThat(KetQuaValidator.tenTimKiem("x".repeat(100))).hasSize(100);}
 @Test void oversizedAndControlInputIsInvalid(){for(String value:new String[]{"x".repeat(101),"An\u0000B","An\u007fB","An\nB","\nAn","An\t","\r"})assertThatThrownBy(()->KetQuaValidator.tenTimKiem(value)).hasMessage("VALIDATION_ERROR");}
}
