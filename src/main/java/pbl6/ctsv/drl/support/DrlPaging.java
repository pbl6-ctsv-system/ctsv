package pbl6.ctsv.drl.support;

/** Standard offset pagination envelope for DRL management collections. */
public record DrlPaging(int number, int size, long totalElements, long totalPages) {

    public static DrlPaging of(int page, int size, long totalElements) {
        return new DrlPaging(page, size, totalElements, Math.ceilDiv(totalElements, size));
    }
}
