package pbl6.ctsv.mghp.dto.round;

import java.util.List;

public final class RoundFilterModels {

    private RoundFilterModels() {
    }

    public record Item(String id, String code, String name, String status, String semesterId, String semesterCode,
            String semesterName, String academicYear) {
    }

    public record Page(List<Item> items, int page, int size, long totalElements, boolean hasMore) {
    }

}
