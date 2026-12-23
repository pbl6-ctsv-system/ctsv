package pbl6.ctsv.mghp.validator.publication;

import java.util.List;
import java.util.Objects;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;

public final class PublicationRules {

    private PublicationRules() {
    }

    public record StepProof(int order, String role, long user, long file, String inputHash, String outputHash,
            String receiptStatus, boolean fileReady, boolean verified) {
    }

    public record DocumentProof(long version, String type, String dataset, boolean current, String state,
            String originalHash, List<StepProof> steps, boolean acknowledged) {
    }

    public static boolean ready(DocumentProof p, String dataset) {
        if (dataset == null || !dataset.matches("[0-9a-f]{64}") || p == null || !p.current
                || !Objects.equals(p.dataset, dataset) || !"completed".equals(p.state) || p.steps.size() != 2)
            return false;
        String first = "bien_ban".equals(p.type) ? "chuyen_vien" : "quyet_dinh".equals(p.type) ? "pho_phong" : null;
        var a = p.steps.getFirst();
        var b = p.steps.getLast();
        return first != null && a.order == 1 && b.order == 2 && first.equals(a.role) && "pho_hieu_truong".equals(b.role)
                && a.user != b.user && p.originalHash != null && Objects.equals(p.originalHash, a.inputHash)
                && Objects.equals(a.outputHash, b.inputHash)
                && p.steps.stream()
                    .allMatch(s -> s.user > 0 && s.file > 0 && s.fileReady && s.verified
                            && "valid".equals(s.receiptStatus) && s.outputHash != null
                            && s.outputHash.matches("[0-9a-f]{64}"))
                && (!"quyet_dinh".equals(p.type) || p.acknowledged);
    }

    public static boolean sameCommand(String oldCode, String oldNote, String code, String note) {
        return Objects.equals(oldCode, code) && Objects.equals(oldNote, note);
    }

    public static boolean applyProjection(int existingRevision, String existingHash, int revision, String hash) {
        if (existingRevision > revision)
            return false;
        if (existingRevision == revision) {
            if (!Objects.equals(existingHash, hash))
                throw IntakeProblem.conflict("PUBLICATION_CONFLICT");
            return false;
        }
        return true;
    }

}
