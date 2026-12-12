package pbl6.ctsv.hocbong.kkht.cauhinh.quytac;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import pbl6.ctsv.hocbong.kkht.cauhinh.quytac.entity.PhienQuyTac;
import pbl6.ctsv.hocbong.kkht.cauhinh.quytac.mapper.*;
import static org.assertj.core.api.Assertions.*;

class HocPhiQuyTacTest {
 @Test void newWriterAndOldDecoderKeepDistinctFormulasAndNoopMeaning(){
  var codec=new QuyTacJsonCodec(QuyTacFixtures.JSON);var row=new PhienQuyTac();row.setFormatVersion((byte)2);
  codec.apply2(row,QuyTacFixtures.commandV2());assertThat(codec.calculation(row).tuitionBasis()).isEqualTo("TUITION_DUE");
  assertThat(codec.command2(row)).isEqualTo(QuyTacFixtures.commandV2());
  row.setTuitionJson(row.getTuitionJson().replace("TUITION_DUE","ACTUAL_PAID_TUITION"));
  ReflectionTestUtils.setField(row,"id",1L);String old=row.getTuitionJson();
  assertThat(codec.command2(row)).isEqualTo(QuyTacFixtures.commandV2());codec.apply2(row,QuyTacFixtures.commandV2());
  assertThat(row.getTuitionJson()).isEqualTo(old);assertThat(codec.calculation(row).tuitionBasis()).isEqualTo("ACTUAL_PAID_TUITION");
 }
}
