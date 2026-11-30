package pbl6.ctsv.hocbong.api;

/** HB application boundary used by the round writer in the same local transaction.
 * Acquire this fence before the rounds fence/root lock; retain through first-use/audit commit.
 */
public interface RulePolicyAccess {
    void serializeWrites();
    void validateSelection(long ruleId,boolean graduation,String programType);
}
