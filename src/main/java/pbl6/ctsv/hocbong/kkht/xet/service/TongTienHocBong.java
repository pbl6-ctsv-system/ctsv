package pbl6.ctsv.hocbong.kkht.xet.service;
import java.math.BigDecimal;
import java.util.Collection;
/** An unknown selected amount makes the complete sum unknown; an empty selection is exactly zero. */
public final class TongTienHocBong {
 public static BigDecimal cong(Collection<BigDecimal> amounts){return amounts.stream().anyMatch(v->v==null)?null:amounts.stream().reduce(BigDecimal.ZERO,BigDecimal::add);}
 public static BigDecimal doc(String amount){return amount==null?null:new BigDecimal(amount);}
 public static BigDecimal conLai(String budget,BigDecimal total){return total==null?null:new BigDecimal(budget).subtract(total);}
 public static boolean bang(BigDecimal value,String text){var other=doc(text);return value==null?other==null:other!=null&&value.compareTo(other)==0;}
 private TongTienHocBong(){}
}
