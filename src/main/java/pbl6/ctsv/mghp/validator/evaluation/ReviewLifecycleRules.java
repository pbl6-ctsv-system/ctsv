package pbl6.ctsv.mghp.validator.evaluation;

public final class ReviewLifecycleRules {

    private ReviewLifecycleRules() {
    }

    public static boolean canEvaluate(String intake, boolean terminal) {
        return "approved".equals(intake) && !terminal;
    }

}
