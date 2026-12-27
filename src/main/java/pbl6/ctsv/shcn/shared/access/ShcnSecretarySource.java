package pbl6.ctsv.shcn.shared.access;

import java.util.List;

/** Evidence of an assigned duty, independent of the permission catalogue and login roles. */
@FunctionalInterface
public interface ShcnSecretarySource {
    record Duty(long userId,long staffId,long unitId,String facultyCode) {}
    List<Duty> resolve(long userId);
    static ShcnSecretarySource none(){return userId->List.of();}
}
