package pbl6.ctsv.hocbong.kkht.dotxet.idempotency;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import pbl6.ctsv.hocbong.kkht.dotxet.validation.DauVaoDotXetValidator;
import pbl6.ctsv.hocbong.kkht.phamvi.validation.PhamViValidator;

/** Canonical creation hashes. Versioned prefixes and ordering preserve stored replay keys. */
public final class YDinhTaoDotXetHasher {
    public static byte[] bamYDinh03(DauVaoDotXetValidator.Create command) {
        var text=new StringBuilder("hocbong:create:0.3|").append(command.hocKyNguonId()).append('|')
            .append(command.catalogRevision()).append('|').append(command.phamVi().mode());
        command.phamVi().groups().stream().sorted(PhamViValidator.PAIRS).forEach(pair->text.append('|').append(pair.cohortId()).append(':').append(pair.majorId()));
        return digest(text.toString());
    }
    /** Pure 0.4 hash, not a writer/parser. T03.3g supplies all validated configuration fields. */
    public static byte[] bamYDinh04(long sourceId,String catalogRevision,PhamViValidator.SelectionV2 phamVi,long quyTacId,boolean graduation,String programType) {
        var text=new StringBuilder("hocbong:create:0.4|").append(sourceId).append('|').append(catalogRevision).append('|').append(phamVi.mode());
        phamVi.groups().forEach(group->text.append('|').append(group.cohortId()).append(':').append(group.nationalMajorId()).append(':').append(group.programId()));
        text.append("|rule:").append(quyTacId).append("|graduation:").append(graduation?'1':'0').append("|programType:").append(programType);
        return digest(text.toString());
    }
    private static byte[] digest(String text) {
        try {return MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));}
        catch(java.security.NoSuchAlgorithmException e) {throw new IllegalStateException(e);}
    }
    public static byte[] bamYDinh05(long sourceId,String revision,PhamViValidator.ProgramSelection phamVi,long quyTacId,boolean graduation,String programType) {
        var text=new StringBuilder("hocbong:create:0.5|").append(sourceId).append('|').append(revision).append('|').append(phamVi.mode());
        phamVi.groups().forEach(p->text.append('|').append(p.nationalMajorId()).append(':').append(p.programId()));
        return digest(text.append("|rule:").append(quyTacId).append("|graduation:").append(graduation?'1':'0').append("|programType:").append(programType).toString());
    }

    private YDinhTaoDotXetHasher() {}
}
