package pbl6.ctsv.mghp.configuration;
/** Query validation for editable policy display codes, independent from stable rule profiles. */
public final class PolicyDisplayCodes {
 public static boolean valid(String value){return value==null||!value.isBlank()&&value.length()<=128;}
 private PolicyDisplayCodes(){}
}
