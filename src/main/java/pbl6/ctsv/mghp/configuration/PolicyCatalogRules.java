package pbl6.ctsv.mghp.configuration;
import java.util.Collection;
/** Business guards for the policy-management delta; SQL still enforces the same rules in transaction. */
final class PolicyCatalogRules {
 static boolean editable(Collection<String> states){return states!=null&&states.stream().allMatch("completed"::equals);}
 static String rootCode(String value){if(value==null||value.isBlank()||value.trim().length()>128)throw ConfigFailure.invalid("code");return value.trim();}
 static String rootName(String value){if(value==null||value.isBlank()||value.trim().length()>512)throw ConfigFailure.invalid("name");return value.trim();}
 private PolicyCatalogRules(){}
}
