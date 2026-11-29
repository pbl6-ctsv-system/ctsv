package pbl6.ctsv.foundation.api;

import java.util.List;

/** Read-only fixed student mappings. Caller owns a transaction; source locks last until commit. */
public interface ScholarshipScopeSource {
    /** Legacy internal-major projection, retained while the 0.3 consumers are migrated. */
    record Group(long cohortId,String cohortCode,long majorId,String majorCode,String majorName,int studentCount) {}
    record Catalog(String revision,List<Group> groups) {
        public Catalog { groups=List.copyOf(groups); }
    }
    Catalog catalog(long sourceSemesterId);

    /** Local Foundation IDs; national major and program must not be inferred from legacy majorId. */
    record GroupV2(long cohortId, String cohortCode,
            long nationalMajorId, String nationalMajorCode, String nationalMajorName,
            long programId, String programCode, String programName,
            String programType, int studentCount) {}
    record CatalogV2(String revision, List<GroupV2> groups) {
        public CatalogV2 { groups = List.copyOf(groups); }
    }

    /**
     * All present students admitted on/before the selected source semester, grouped by
     * cohort/national major/program. Labels and the normalized CN/KS type may be null.
     * A legacy provider cannot silently supply an empty catalog for this new contract.
     */
    default CatalogV2 catalogV2(long sourceSemesterId) {
        throw new FoundationAccess.Failure(503, "SCOPE_SOURCE_UNAVAILABLE", "sourceSemesterId");
    }

    /** Programme catalogue: no student/cohort read, admission is the programme's mapped semester. */
    record Program(long nationalMajorId,String nationalMajorCode,String nationalMajorName,
            long programId,String programCode,String programName,String programType,
            long startSemesterId,String startSemesterCode) {}
    record ProgramCatalog(String revision,List<Program> programs) {
        public ProgramCatalog { programs=List.copyOf(programs); }
    }
    record ProgramCount(long programId,int studentCount) {}
    record ProgramRoster(String revision,List<ProgramCount> counts) {
        public ProgramRoster { counts=List.copyOf(counts); }
    }
    default ProgramCatalog programCatalog(long sourceSemesterId) {
        throw new FoundationAccess.Failure(503,"SCOPE_SOURCE_UNAVAILABLE","sourceSemesterId");
    }
    /** Selected IDs only; caller keeps this transaction through snapshot/pointer/audit commit. */
    default ProgramRoster programRoster(long sourceSemesterId,List<Long> programIds) {
        throw new FoundationAccess.Failure(503,"SCOPE_SOURCE_UNAVAILABLE","sourceSemesterId");
    }
}
