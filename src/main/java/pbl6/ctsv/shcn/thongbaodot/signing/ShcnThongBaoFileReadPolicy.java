package pbl6.ctsv.shcn.thongbaodot.signing;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shared.files.FileReadPolicy;
import pbl6.ctsv.shcn.thongbaodot.reference.ThongBaoDotReferencePort;
import pbl6.ctsv.shcn.thongbaodot.repository.ThongBaoDotRepository;
public final class ShcnThongBaoFileReadPolicy implements FileReadPolicy {
 private final ThongBaoDotReferencePort reference;private final ThongBaoDotRepository repository;
 public ShcnThongBaoFileReadPolicy(ThongBaoDotReferencePort reference,ThongBaoDotRepository repository){this.reference=reference;this.repository=repository;}
 @Override public boolean canRead(long file,FoundationAccess.Identity identity){if(!repository.ownsFile(file))return false;var actor=reference.permissions(identity);if(!actor.read()||!repository.visibleFile(file,actor.prepare()))throw new FoundationAccess.Failure(404,"NOT_FOUND",null);return true;}
}
