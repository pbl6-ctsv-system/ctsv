package pbl6.ctsv.hocbong.sponsorship.award;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
class AwardRulesTest {
 AwardLedgerDtos.Entry entry(String id,String amount,String parent){return new AwardLedgerDtos.Entry(id,null,"SYN",amount,"2026-12-25","TEST",id,"2026-12-25T00:00:00Z","2026-12-25T00:00:00Z","1",parent,parent==null?null:"SYN điều chỉnh",null);}
 @Test void emptyAndSignedAdjustmentsUseExactMoney(){assertThat(AwardRules.total(List.of())).isEqualTo("0");assertThat(AwardRules.total(List.of(entry("1","9007199254740993",null),entry("2","-3","1")))).isEqualTo("9007199254740990");}
 @Test void belowEqualAboveThresholdOnlyMarksAcceptedOrManualWaiting(){for(String total:List.of("4999999","5000000","5000001")){assertThat(AwardRules.waitingCouncil("TRUNG_TUYEN",total,"5000000")).isEqualTo(!total.equals("4999999"));assertThat(AwardRules.waitingCouncil("KHONG_TRUNG_TUYEN",total,"5000000")).isFalse();assertThat(AwardRules.waitingCouncil("CHO_HOI_DONG",total,"5000000")).isTrue();}}
 @Test void orphanOrNegativeAdjustedGrantFailsClosed(){assertThatThrownBy(()->AwardRules.total(List.of(entry("2","-1","1")))).hasMessage("LEDGER_INTEGRITY_FAILED");assertThatThrownBy(()->AwardRules.total(List.of(entry("1","1",null),entry("2","-2","1")))).hasMessage("LEDGER_INTEGRITY_FAILED");}
 @Test void totalOverflowDoesNotRoundOrClamp(){assertThatThrownBy(()->AwardRules.total(List.of(entry("1","9999999999999999999",null),entry("2","1",null)))).hasMessage("LEDGER_AMOUNT_OVERFLOW");}
}
