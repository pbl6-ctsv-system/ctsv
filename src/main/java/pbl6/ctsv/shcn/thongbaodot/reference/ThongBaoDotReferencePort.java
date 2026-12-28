package pbl6.ctsv.shcn.thongbaodot.reference;

import pbl6.ctsv.shcn.thongbaodot.dto.ThongBaoDotDtos.Schedule;

public interface ThongBaoDotReferencePort {
    record Actor(long userId, String accountId, boolean read, boolean prepare, boolean submit,
            boolean scheduleRead, boolean approveSign) {
        public Actor(long userId, String accountId, boolean read, boolean prepare, boolean submit,
                boolean scheduleRead) {
            this(userId, accountId, read, prepare, submit, scheduleRead, false);
        }
    }

    long sourceId();

    Schedule schedule(long dot);
}
